"""Builds the kit for personal use on Windows: the installer, the menu, the example and the guides.

    python build_kit.py --app-image docgen-desktop/target/package/app-image/DocGen \
        --installer docgen-desktop/target/package/installer/DocGen-0.1.0.msi \
        --output docgen-desktop/target/package/kit

Nothing here is written twice: the guides are the ones of docs/usuario, the notes of the version
the ones of docs/releases, and a link of theirs to another page of the repository becomes a link to
that page on GitHub, at the commit of the package.
The version and the commit are the ones the package itself carries. Standard library only.
"""

from __future__ import annotations

import argparse
import hashlib
import re
import shutil
import sys
from pathlib import Path
from posixpath import normpath

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
GUIDES = "docs/usuario"
NOTES = "docs/releases"
REPOSITORY = "https://github.com/brunocorreia-dev/docgen"
LINK = re.compile(r"(?<!!)\[([^\]]*)\]\(([^)\s]+)\)")
BOM = b"\xef\xbb\xbf"


class KitError(Exception):
    """Something the kit needs is missing or wrong."""


def build_information(app_image: Path) -> dict[str, str]:
    """The version, the commit and the time of the build, as the package records them."""
    file = app_image / "app" / "docgen-build.properties"
    if not file.is_file():
        raise KitError(f"the package does not say which build it is: {file} is missing")
    values = dict(
        line.split("=", 1) for line in file.read_text("utf-8").splitlines() if "=" in line
    )
    if missing := {"version", "built-at"} - values.keys():
        raise KitError(f"{file} has no {', '.join(sorted(missing))}")
    return values


def for_windows(text: str) -> str:
    """The text with the line endings that every Windows program reads."""
    return text.replace("\r\n", "\n").replace("\n", "\r\n")


def with_working_links(text: str, page: str, commit: str) -> str:
    """The page with links that work in the kit: guides and notes are in one folder there, and the
    rest of the repository is on GitHub."""
    folder = page.rpartition("/")[0]

    def replace(match: re.Match[str]) -> str:
        label, target = match.groups()
        path, mark, anchor = target.partition("#")
        if not path or "://" in path or path.startswith("mailto:"):
            return match.group(0)
        resolved = normpath(f"{folder}/{path}")
        if not (ROOT / resolved).exists():
            raise KitError(f"{page} links to {target}, which does not exist")
        parent, _, name = resolved.rpartition("/")
        if parent in (GUIDES, NOTES) and name.endswith(".md"):
            return f"[{label}]({name}{mark}{anchor})"
        kind = "tree" if (ROOT / resolved).is_dir() else "blob"
        return f"[{label}]({REPOSITORY}/{kind}/{commit}/{resolved}{mark}{anchor})"

    return LINK.sub(replace, text)


def check_links(kit: Path) -> None:
    """Every relative link of the pages at the root and of the guides leads to a file of the kit."""
    for page in [*kit.glob("*.md"), *(kit / "documentation").glob("*.md")]:
        for _, target in LINK.findall(page.read_text("utf-8")):
            path = target.partition("#")[0]
            if path and "://" not in path and not (page.parent / path).is_file():
                raise KitError(
                    f"{page.relative_to(kit)} links to {target}, which is not in the kit"
                )


def checksums(kit: Path) -> str:
    """One line for each file of the kit, in the form that sha256sum reads."""
    files = sorted(file for file in kit.rglob("*") if file.is_file())
    return "".join(
        f"{hashlib.sha256(file.read_bytes()).hexdigest()}  {file.relative_to(kit).as_posix()}\n"
        for file in files
    )


def build(app_image: Path, installer: Path, output: Path) -> Path:
    """Writes the kit into the folder, which must not exist yet, and returns it."""
    if output.exists():
        raise KitError(f"{output} already exists; delete it first")
    if not installer.is_file():
        raise KitError(f"no installer at {installer}")
    build_info = build_information(app_image)
    commit = build_info.get("commit", "")
    output.mkdir(parents=True)

    (output / "installer").mkdir()
    shutil.copy2(installer, output / "installer")
    values = {
        "@VERSION@": build_info["version"],
        "@COMMIT@": commit[:12] or "desconhecido",
        "@BUILT_AT@": build_info["built-at"],
        "@INSTALLER@": installer.name,
    }
    first = (HERE / "README-FIRST.md").read_text("utf-8")
    for name, value in values.items():
        first = first.replace(name, value)
    write(output / "README-FIRST.md", first)

    write(output / "DocGen.cmd", (HERE / "DocGen.cmd").read_text("ascii"))
    # Windows PowerShell 5.1 reads a script without this mark in the encoding of the system. Only
    # the kit has it: no source of the repository holds a character that nobody sees.
    for script in sorted((HERE / "windows").glob("*.ps1")):
        write(output / "windows" / script.name, script.read_text("utf-8"), BOM)

    shutil.copytree(
        HERE / "sample-project",
        output / "examples" / "sample-project",
        ignore=shutil.ignore_patterns("__pycache__", "*.pyc", ".venv", ".env", "build", "*.log"),
    )
    guides = sorted(f"{GUIDES}/{file.name}" for file in (ROOT / GUIDES).glob("*.md"))
    notes = [f"{NOTES}/{build_info['version']}{language}.md" for language in ("", ".pt-BR")]
    for page in guides + notes:
        if not (ROOT / page).is_file():
            raise KitError(f"this version has no notes: {page} does not exist")
        text = with_working_links((ROOT / page).read_text("utf-8"), page, commit or "main")
        write(output / "documentation" / Path(page).name, text)
    for legal in ("LICENSE", "NOTICE"):
        shutil.copy2(ROOT / legal, output)

    check_links(output)
    (output / "checksums").mkdir()
    (output / "checksums" / "SHA256SUMS").write_bytes(checksums(output).encode("utf-8"))
    return output


def write(file: Path, text: str, mark: bytes = b"") -> None:
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_bytes(mark + for_windows(text).encode("utf-8"))


def main(arguments: list[str]) -> int:
    parser = argparse.ArgumentParser(description="Builds the kit for personal use on Windows.")
    parser.add_argument("--app-image", type=Path, required=True, help="the folder of DocGen.exe")
    parser.add_argument("--installer", type=Path, required=True, help="the .msi of the same build")
    parser.add_argument("--output", type=Path, required=True, help="the folder to create")
    options = parser.parse_args(arguments)
    try:
        kit = build(options.app_image, options.installer, options.output)
    except KitError as error:
        print(f"kit: {error}", file=sys.stderr)
        return 1
    count = sum(1 for file in kit.rglob("*") if file.is_file())
    print(f"kit: {count} files in {kit}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
