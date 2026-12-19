"""Writes the legal folder of the DocGen installers: DocGen's license and every third-party
component the installer ships, with its version, license and license texts.

Run it with the Python of the engine build environment (docgen-ai/target/engine-venv), which
holds the distributions PyInstaller bundled: their metadata says which license each one has.
package.sh does this; see infrastructure/packaging/legal/README.md.

Output (--out):
  LICENSE, NOTICE                DocGen's own license and notice
  THIRD-PARTY-NOTICES.md         every shipped component, its version, license and source
  licenses/<SPDX id>.txt         the full text of each license named in the list
  java/<artifact>-<version>/     license and notice files found inside each jar
  python/<name>-<version>/       license files of each Python distribution in the engine
  openjfx/, cpython/, pyinstaller/
                                 texts of components that ship no license file of their own

It fails (exit 1) when a shipped component has no known license, when a license has no text in
infrastructure/packaging/legal/texts, or when a jar or a bundled file cannot be traced to a
component: a release never ships something it cannot account for.

Standard library only; Python 3.13 (the engine's version).
"""

from __future__ import annotations

import argparse
import ast
import importlib.metadata
import json
import os
import re
import shutil
import sys
import sysconfig
import zipfile
from dataclasses import dataclass, field
from pathlib import Path, PurePosixPath
from typing import Any
from urllib.parse import parse_qs, urlsplit

HERE = Path(__file__).resolve().parent
TEXTS = HERE / "texts"

# License names that some POMs give instead of an SPDX identifier, mapped to SPDX expressions.
ALIASES = {
    "EPL 1.0": "EPL-1.0",
    "EPL 2.0": "EPL-2.0",
    "GPL-2.0-with-classpath-exception": "GPL-2.0-only WITH Classpath-exception-2.0",
}

# Source links that no rule in source_url() can repair, by group:artifact. JGit's POM appends the
# artifactId to its Gerrit repository, both in the SCM and in the website link.
SOURCES = {
    "org.eclipse.jgit:org.eclipse.jgit": "https://eclipse.gerrithub.io/admin/repos/eclipse-jgit/jgit",
}

# Python distributions whose metadata has no SPDX expression.
PYTHON_LICENSES = {
    # The bootloader in the engine executable: GPL-2.0-or-later with an exception that allows
    # any license for the bundled program; the runtime hooks are Apache-2.0 (its COPYING.txt).
    "pyinstaller": "GPL-2.0-or-later WITH Bootloader-exception AND Apache-2.0",
    # Runtime hooks only: Apache-2.0 (the other files are GPL-2.0-or-later and are not bundled).
    "pyinstaller-hooks-contrib": "Apache-2.0",
}

# Project-URL labels that name the source repository, normalized as PEP 753 does (lower case,
# no punctuation or spaces): "Source Code" counts, "Code of Conduct" does not.
SOURCE_LABELS = {"source", "sourcecode", "repository", "code", "github"}

# Licenses whose terms ask for the component's own copyright notice to be reproduced.
NOTICE_LICENSES = {"MIT", "BSD-2-Clause", "BSD-3-Clause", "0BSD", "ISC"}

# DocGen's own launcher jars, renamed by package.sh; DocGen's LICENSE covers them.
APPLICATION_JARS = {"docgen-desktop.jar", "docgen-cli.jar"}

# Exceptions without an SPDX text file: the license text of the distribution carries them.
TEXT_IN_COMPONENT = {"Bootloader-exception"}

# Shared libraries that PyInstaller collects from the system, by file name.
SYSTEM_LIBRARIES = [
    (
        re.compile(r"libgcc_s\.so\.\d+$"),
        "GCC runtime library (libgcc_s)",
        "GPL-3.0-or-later WITH GCC-exception-3.1",
        "https://gcc.gnu.org",
    ),
    (
        re.compile(r"(?i)(vcruntime|msvcp)\d+(_\d+)?\.dll$"),
        "Microsoft Visual C++ runtime",
        None,
        "https://learn.microsoft.com/cpp/windows/redistributing-visual-cpp-files",
    ),
    (
        re.compile(r"(?i)(api-ms-win-.*|ucrtbase)\.dll$"),
        "Microsoft Universal C runtime",
        None,
        "https://learn.microsoft.com/cpp/windows/universal-crt-deployment",
    ),
]

LICENSE_FILE = re.compile(
    r"(?i)^(licen[cs]e|copying|notice|copyright|authors|third[-_]party[-_\w]*)([-.][\w.-]*)?$"
)


class LegalError(Exception):
    pass


@dataclass
class Component:
    group: str
    name: str
    version: str
    license: str
    source: str = ""
    files: list[str] = field(default_factory=list)


def ids(expression: str) -> set[str]:
    """The license and exception identifiers in an SPDX expression."""
    tokens = re.split(r"[\s()]+", expression)
    return {t for t in tokens if t and t not in {"AND", "OR", "WITH"}}


def copy_license_texts(expressions: list[str], out: Path) -> list[str]:
    needed = set().union(*(ids(e) for e in expressions)) - TEXT_IN_COMPONENT
    missing = sorted(i for i in needed if not (TEXTS / "spdx" / f"{i}.txt").is_file())
    if missing:
        raise LegalError(
            "no license text in infrastructure/packaging/legal/texts/spdx for: "
            + ", ".join(missing)
        )
    (out / "licenses").mkdir(parents=True, exist_ok=True)
    for i in sorted(needed):
        shutil.copyfile(TEXTS / "spdx" / f"{i}.txt", out / "licenses" / f"{i}.txt")
    return sorted(needed)


# Java ------------------------------------------------------------------------------------------


def sbom_license(component: dict[str, Any]) -> str:
    parts: list[str] = []
    for entry in component.get("licenses", []):
        if "expression" in entry:
            parts.append(str(entry["expression"]))
            continue
        lic = entry.get("license", {})
        value = lic.get("id") or ALIASES.get(lic.get("name", ""))
        if not value:
            raise LegalError(
                f"{component['group']}:{component['name']}: unknown license {lic!r}; "
                "add it to ALIASES in third_party.py"
            )
        parts.append(ALIASES.get(value, value))
    if not parts:
        raise LegalError(f"{component['group']}:{component['name']}: no license in the SBOM")
    # A POM that lists several licenses offers a choice between them.
    return " OR ".join(f"({p})" if " " in p and len(parts) > 1 else p for p in parts)


def jar_file_name(component: dict[str, Any]) -> str:
    qualifiers = parse_qs(urlsplit(component.get("purl", "")).query)
    classifier = qualifiers.get("classifier", [""])[0]
    suffix = f"-{classifier}" if classifier else ""
    return f"{component['name']}-{component['version']}{suffix}.jar"


def source_of(component: dict[str, Any]) -> str:
    override = SOURCES.get(f"{component['group']}:{component['name']}")
    if override:
        return override
    for kind in ("vcs", "website"):
        for reference in component.get("externalReferences", []):
            if reference.get("type") == kind:
                return source_url(str(reference["url"]))
    return ""


def source_url(url: str) -> str:
    """A link a person can open, from a POM's source or website link.

    POMs give the SCM form (scm:git:git@github.com:owner/repo.git), and Maven appends each
    module's artifactId to the link it inherits from a parent POM, which gives pages that do not
    exist (https://github.com/qos-ch/logback/logback-classic). On GitHub the first two path
    segments are always the repository, so the link becomes its root. Other hosts have no such
    rule: their links stay as the POM gives them, and SOURCES repairs the ones that are wrong.
    """
    url = re.sub(r"^scm:[a-z]+:", "", url.strip())
    ssh = re.match(r"^(?:ssh://)?git@([^:/]+)[:/](.+)$", url)
    if ssh:
        url = f"https://{ssh.group(1)}/{ssh.group(2)}"
    parts = urlsplit(url)
    segments = [s for s in parts.path.split("/") if s]
    if parts.hostname == "github.com" and len(segments) >= 2:
        return f"https://github.com/{segments[0]}/{segments[1].removesuffix('.git')}"
    return url


def sbom_components(sboms: list[Path]) -> dict[str, dict[str, Any]]:
    """The components of several CycloneDX SBOMs, by jar file name.

    package.sh passes one SBOM per application module (desktop and CLI): they share most of their
    dependencies, and the shared jar is the same file in both, so the first entry is kept.
    """
    by_file: dict[str, dict[str, Any]] = {}
    for sbom in sboms:
        bom = json.loads(sbom.read_text(encoding="utf-8"))
        for component in bom.get("components", []):
            by_file.setdefault(jar_file_name(component), component)
    return by_file


def java_components(
    sboms: list[Path], jar_dirs: list[Path], own_group: str, out: Path
) -> list[Component]:
    by_file = sbom_components(sboms)
    components = []
    jars = sorted(p for d in jar_dirs for p in d.glob("*.jar"))
    if not jars:
        raise LegalError(f"no jars in {', '.join(map(str, jar_dirs))}")
    for jar in jars:
        if jar.name in APPLICATION_JARS:
            continue
        entry = by_file.get(jar.name)
        if entry is None:
            raise LegalError(
                f"{jar.name} is packaged but in none of the SBOMs {', '.join(map(str, sboms))}"
            )
        if entry.get("group") == own_group:
            continue
        component = Component(
            entry["group"], entry["name"], entry["version"], sbom_license(entry), source_of(entry)
        )
        with zipfile.ZipFile(jar) as archive:
            for info in archive.infolist():
                path = PurePosixPath(info.filename)
                if not info.is_dir() and is_legal_entry(path):
                    keep(component, out, f"java/{jar.stem}/{path}", archive.read(info))
        vendored = TEXTS / "java" / component.group
        if vendored.is_dir():
            for file in sorted(vendored.iterdir()):
                keep(component, out, f"java/{jar.stem}/{file.name}", file.read_bytes())
        if not component.files and needs_copyright_file(component.license):
            raise LegalError(
                f"{jar.name}: {component.license} needs the component's copyright notice, and "
                f"the jar has none; add its license file to texts/java/{component.group}/"
            )
        components.append(component)
    return components


def keep(component: Component, out: Path, relative: str, data: bytes) -> None:
    """Writes one license file of a component into the legal folder. Two files that land on the
    same name stop the build: overwriting one would silently drop a license text."""
    target = out / relative
    if target.exists():
        raise LegalError(f"{component.name}: two license files would be written to {relative}")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)
    component.files.append(relative)


def is_legal_entry(path: PurePosixPath) -> bool:
    """License, notice and about files at the jar root, in META-INF and in licenses/ folders."""
    parents = [p.lower() for p in path.parts[:-1]]
    if parents and parents[-1] == "licenses" and len(parents) <= 2:
        return True
    if parents not in ([], ["meta-inf"]):
        return False
    return bool(LICENSE_FILE.match(path.name)) or path.name.lower() == "about.html"


def needs_copyright_file(expression: str) -> bool:
    """True when every license on offer requires the copyright notice of the component itself,
    which no generic license text carries (MIT, BSD)."""
    choices = [c.strip(" ()") for c in expression.split(" OR ")]
    return all(ids(c) <= NOTICE_LICENSES for c in choices)


# Python ----------------------------------------------------------------------------------------


def toc_sources(build: Path) -> list[Path]:
    """Source paths of everything PyInstaller put into the engine.

    Each table of contents holds one list of (name, source path, type) entries. A namespace
    package (opentelemetry, for one) has no file of its own: its source path is "-".
    """
    sources = []
    for name in ("PYZ-00.toc", "PKG-00.toc", "COLLECT-00.toc"):
        toc = ast.literal_eval((build / name).read_text(encoding="utf-8"))
        entries = next((part for part in toc if isinstance(part, list)), None)
        if entries is None:
            raise LegalError(f"{build / name}: no list of entries; has PyInstaller changed?")
        for entry in entries:
            if isinstance(entry, tuple) and len(entry) == 3 and entry[1] and entry[1] != "-":
                sources.append(Path(entry[1]))
    if not sources:
        raise LegalError(f"no files in the PyInstaller tables of contents in {build}")
    return sources


def resolved(path: Path) -> Path:
    try:
        return path.resolve()
    except OSError:
        return path.absolute()


def key(path: Path) -> str:
    """A comparable form of a path: Windows paths differ in case between tools."""
    return os.path.normcase(str(resolved(path)))


def under(path: str, root: str) -> bool:
    return path == root or path.startswith(root.rstrip(os.sep) + os.sep)


def python_license(dist: importlib.metadata.Distribution) -> str:
    metadata = dist.metadata
    name = metadata["Name"].lower().replace("_", "-")
    if name in PYTHON_LICENSES:
        return PYTHON_LICENSES[name]
    if metadata.get("License-Expression"):
        return metadata["License-Expression"]
    value = (metadata.get("License") or "").strip()
    if value and (TEXTS / "spdx" / f"{value}.txt").is_file():
        return value
    raise LegalError(
        f"Python distribution {metadata['Name']}: no SPDX license expression; "
        "add it to PYTHON_LICENSES in third_party.py"
    )


def python_components(
    build: Path, project_root: Path, out: Path
) -> tuple[list[Component], list[Component]]:
    site_packages = sorted({sysconfig.get_path("purelib"), sysconfig.get_path("platlib")})
    owners: dict[str, importlib.metadata.Distribution] = {}
    for dist in importlib.metadata.distributions(path=site_packages):
        for file in dist.files or []:
            owners[key(Path(str(dist.locate_file(file))))] = dist
    packages = [key(Path(p)) for p in site_packages]
    base = key(Path(sys.base_prefix))
    own = key(project_root)
    used: dict[str, importlib.metadata.Distribution] = {}
    system: dict[str, Component] = {}
    for source in toc_sources(build):
        path = key(source)
        owner = owners.get(path)
        if owner is not None:
            name = owner.metadata["Name"]
            if name.lower().replace("_", "-") != "docgen-ai":
                used[name] = owner
        elif any(under(path, p) for p in packages):
            raise LegalError(f"the engine bundles {source}, which no Python distribution owns")
        elif under(path, base) or under(path, own):
            # CPython, listed on its own in write(); DocGen's code; and PyInstaller's build
            # output (its loader modules), covered by the PyInstaller entry.
            continue
        else:
            for pattern, label, expression, link in SYSTEM_LIBRARIES:
                if pattern.search(Path(source).name):
                    system[label] = Component("", label, "", expression or "", link)
                    break
            else:
                raise LegalError(f"the engine bundles {source}, which no known component owns")
    components = [
        python_component(used[name], f"python/{name}-{used[name].version}", out)
        for name in sorted(used, key=str.lower)
    ]
    return components, sorted(system.values(), key=lambda c: c.name)


def python_component(dist: importlib.metadata.Distribution, folder: str, out: Path) -> Component:
    """A Python distribution, with the license files of its metadata copied to out/folder at
    their path inside the .dist-info folder (licenses/ for PEP 639 distributions)."""
    name = dist.metadata["Name"]
    component = Component(
        "", name, dist.version, python_license(dist), python_source(dist.metadata)
    )
    for file in dist.files or []:
        parts = PurePosixPath(str(file)).parts
        in_metadata = len(parts) > 1 and parts[0].endswith(".dist-info")
        if in_metadata and ("licenses" in parts or LICENSE_FILE.match(parts[-1])):
            data = Path(str(dist.locate_file(file))).read_bytes()
            keep(component, out, f"{folder}/{PurePosixPath(*parts[1:])}", data)
    if not component.files:
        raise LegalError(f"Python distribution {name} {dist.version} ships no license file")
    return component


def python_source(metadata: Any) -> str:
    for entry in metadata.get_all("Project-URL") or []:
        label, _, url = entry.partition(",")
        if re.sub(r"[^a-z]", "", label.lower()) in SOURCE_LABELS and url.strip():
            return str(url.strip())
    return str(metadata.get("Home-page") or "")


# Output ----------------------------------------------------------------------------------------


def copy_tree(source: Path, target: Path) -> list[str]:
    target.mkdir(parents=True, exist_ok=True)
    names = []
    for file in sorted(source.iterdir()):
        shutil.copyfile(file, target / file.name)
        names.append(f"{target.name}/{file.name}")
    return names


def runtime_release(runtime: Path) -> dict[str, str]:
    values = {}
    release = runtime / "release"
    if release.is_file():
        for line in release.read_text(encoding="utf-8").splitlines():
            name, _, value = line.partition("=")
            values[name.strip()] = value.strip().strip('"')
    return values


def table(components: list[Component]) -> list[str]:
    rows = [
        "| Componente | Versão | Licença | Arquivos de licença | Código-fonte |",
        "|---|---|---|---|---|",
    ]
    for c in components:
        name = f"{c.group}:{c.name}" if c.group else c.name
        files = "<br>".join(f if " " in f else f"`{f}`" for f in c.files) or "—"
        rows.append(
            f"| {name} | {c.version or '—'} | `{c.license or 'ver código-fonte'}` "
            f"| {files} | {c.source or '—'} |"
        )
    return rows


def write(args: argparse.Namespace) -> None:
    out: Path = args.out
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    root: Path = args.project_root
    shutil.copyfile(root / "LICENSE", out / "LICENSE")
    shutil.copyfile(root / "NOTICE", out / "NOTICE")

    java = java_components(args.sbom, args.jars, args.own_group, out)
    python, system = python_components(args.engine_build, root, out)
    openjfx = copy_tree(TEXTS / "openjfx", out / "openjfx")
    cpython = copy_tree(TEXTS / "cpython", out / "cpython")
    if not any(c.name.lower() == "pyinstaller" for c in python):
        # The bootloader is in the engine even when no PyInstaller module is bundled.
        try:
            dist = importlib.metadata.distribution("pyinstaller")
        except importlib.metadata.PackageNotFoundError as error:
            raise LegalError(
                "PyInstaller is not installed in the engine build environment"
            ) from error
        python.append(python_component(dist, "pyinstaller", out))

    release = runtime_release(args.runtime)
    java_version = release.get("JAVA_RUNTIME_VERSION") or release.get("JAVA_VERSION", "")
    openjfx_version = next((c.version for c in java if c.group == "org.openjfx"), "")
    python_version = ".".join(map(str, sys.version_info[:3]))
    fixed = [
        Component(
            "",
            "OpenJDK (runtime Java)",
            java_version,
            "GPL-2.0-only WITH Classpath-exception-2.0",
            release.get("IMPLEMENTOR_URL") or "https://openjdk.org",
            ["pasta legal do runtime Java do aplicativo, um arquivo por módulo"],
        ),
        Component(
            "",
            "OpenJFX (módulos javafx.base, javafx.graphics, javafx.controls)",
            openjfx_version,
            "GPL-2.0-only WITH Classpath-exception-2.0",
            "https://github.com/openjdk/jfx21u",
            openjfx,
        ),
        Component(
            "",
            "CPython (interpretador e biblioteca padrão da engine)",
            python_version,
            "PSF-2.0",
            "https://github.com/python/cpython",
            cpython,
        ),
    ]
    expressions = [c.license for c in java + python + system + fixed if c.license]
    licenses = copy_license_texts(expressions, out)

    lines = [
        "# Avisos de terceiros",
        "",
        f"DocGen {args.version}, sob a licença Apache 2.0: `LICENSE` e `NOTICE` nesta pasta.",
        "",
        "O instalador inclui os componentes abaixo, cada um com a sua licença. Quando um",
        "componente oferece mais de uma licença (`OR`), vale a escolha de quem o redistribui; os",
        "textos de todas estão em `licenses/`. Os arquivos de licença e de aviso que cada",
        "componente traz estão nas pastas indicadas.",
        "",
        "## Runtime Java, OpenJFX e Python",
        "",
        *table(fixed),
        "",
        "## Bibliotecas Java",
        "",
        *table(sorted(java, key=lambda c: (c.group, c.name))),
        "",
        "## Engine de IA (Python)",
        "",
        *table(python),
    ]
    if system:
        lines += ["", "## Bibliotecas do sistema incluídas na engine", "", *table(system)]
    lines += ["", "## Textos das licenças", "", *(f"- `licenses/{i}.txt`" for i in licenses), ""]
    (out / "THIRD-PARTY-NOTICES.md").write_text("\n".join(lines), encoding="utf-8")
    print(
        f"legal: {len(java)} Java, {len(python)} Python, {len(system)} system components; "
        f"{len(licenses)} license texts -> {out}"
    )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--project-root", type=Path, required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument(
        "--sbom",
        type=Path,
        nargs="+",
        required=True,
        help="CycloneDX JSON of the runtime dependencies of each packaged module",
    )
    parser.add_argument(
        "--jars", type=Path, nargs="+", required=True, help="folders with the packaged jars"
    )
    parser.add_argument("--own-group", default="io.github.brunocorreiadev")
    parser.add_argument("--runtime", type=Path, required=True, help="the jlink runtime")
    parser.add_argument(
        "--engine-build",
        type=Path,
        required=True,
        help="PyInstaller work folder with the tables of contents (*.toc)",
    )
    args = parser.parse_args()
    if not sysconfig.get_path("purelib"):
        print(
            "third_party.py: no site-packages; run it in the engine build environment",
            file=sys.stderr,
        )
        return 1
    try:
        write(args)
    except LegalError as error:
        print(f"third_party.py: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
