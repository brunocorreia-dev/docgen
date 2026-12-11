"""Build manifests and their declared dependencies: Maven, npm and Python.

Versions are reported exactly as declared (Maven properties are not resolved, version ranges are
kept). A manifest that cannot be read keeps its entry with an ``error`` and no dependencies.
"""

import json
import re
import tomllib
import xml.etree.ElementTree as ET
from collections.abc import Callable, Sequence
from pathlib import PurePosixPath
from typing import Any

from docgen_ai.contract import ContextFile, Dependency, ManifestFacts

MAX_DEPENDENCIES = 500
_POM_NS = re.compile(r"^\{[^}]*\}")
# PEP 508: the name, then optional extras, then the rest (version specifiers and markers).
_PEP508 = re.compile(r"^\s*([A-Za-z0-9][A-Za-z0-9._-]*)\s*(\[[^\]]*\])?\s*(.*)$")
_NPM_SECTIONS = {
    "dependencies": "runtime",
    "devDependencies": "dev",
    "peerDependencies": "peer",
    "optionalDependencies": "optional",
}


class ManifestError(Exception):
    pass


def read_manifests(files: Sequence[ContextFile]) -> list[ManifestFacts]:
    found: list[ManifestFacts] = []
    for file in files:
        reader = _reader_for(file.path)
        if reader is None:
            continue
        ecosystem, read = reader
        try:
            found.append(read(file))
        except ManifestError as error:
            found.append(
                ManifestFacts(
                    path=file.path, ecosystem=ecosystem, dependencies=[], error=str(error)
                )
            )
    return found


type Reader = Callable[[ContextFile], ManifestFacts]


def _reader_for(path: str) -> tuple[str, Reader] | None:
    name = PurePosixPath(path).name
    if name == "pom.xml":
        return "maven", read_pom
    if name == "package.json":
        return "npm", read_package_json
    if name == "pyproject.toml":
        return "python", read_pyproject
    if re.fullmatch(r"requirements([-_.][A-Za-z0-9_-]+)?\.txt", name):
        return "python", read_requirements
    return None


# ---------- Maven ----------


def read_pom(file: ContextFile) -> ManifestFacts:
    # The standard parser does not fetch external entities; documents that declare a DTD or
    # entities are refused outright so that entity expansion cannot be abused either.
    if "<!DOCTYPE" in file.content or "<!ENTITY" in file.content:
        raise ManifestError("pom.xml with a DOCTYPE or entity declaration is not read")
    try:
        root = ET.fromstring(file.content)  # noqa: S314 - DTDs refused above
    except ET.ParseError as error:
        raise ManifestError(f"malformed XML: {error}") from None
    if _local(root.tag) != "project":
        raise ManifestError("root element is not <project>")
    group = _child_text(root, "groupId") or _child_text(_child(root, "parent"), "groupId")
    artifact = _child_text(root, "artifactId")
    version = _child_text(root, "version") or _child_text(_child(root, "parent"), "version")
    dependencies: list[Dependency] = []
    for dependency in _children(_child(root, "dependencies"), "dependency"):
        dep_group = _child_text(dependency, "groupId")
        dep_artifact = _child_text(dependency, "artifactId")
        if not dep_artifact:
            continue
        dependencies.append(
            Dependency(
                name=f"{dep_group}:{dep_artifact}" if dep_group else dep_artifact,
                version=_child_text(dependency, "version"),
                scope=_child_text(dependency, "scope") or "compile",
            )
        )
    return ManifestFacts(
        path=file.path,
        ecosystem="maven",
        name=f"{group}:{artifact}" if group and artifact else artifact,
        version=version,
        dependencies=dependencies[:MAX_DEPENDENCIES],
    )


def _local(tag: str) -> str:
    return _POM_NS.sub("", tag)


def _child(element: ET.Element | None, name: str) -> ET.Element | None:
    if element is None:
        return None
    return next((child for child in element if _local(child.tag) == name), None)


def _children(element: ET.Element | None, name: str) -> list[ET.Element]:
    if element is None:
        return []
    return [child for child in element if _local(child.tag) == name]


def _child_text(element: ET.Element | None, name: str) -> str | None:
    child = _child(element, name)
    if child is None or child.text is None:
        return None
    text = child.text.strip()
    return text or None


# ---------- npm ----------


def read_package_json(file: ContextFile) -> ManifestFacts:
    try:
        data = json.loads(file.content)
    except ValueError as error:
        raise ManifestError(f"malformed JSON: {error}") from None
    if not isinstance(data, dict):
        raise ManifestError("package.json is not a JSON object")
    dependencies: list[Dependency] = []
    for section, scope in _NPM_SECTIONS.items():
        entries = data.get(section)
        if not isinstance(entries, dict):
            continue
        for name, version in entries.items():
            dependencies.append(
                Dependency(
                    name=str(name),
                    version=version if isinstance(version, str) else None,
                    scope=scope,
                )
            )
    return ManifestFacts(
        path=file.path,
        ecosystem="npm",
        name=_string(data.get("name")),
        version=_string(data.get("version")),
        dependencies=dependencies[:MAX_DEPENDENCIES],
    )


# ---------- Python ----------


def read_pyproject(file: ContextFile) -> ManifestFacts:
    try:
        data = tomllib.loads(file.content)
    except tomllib.TOMLDecodeError as error:
        raise ManifestError(f"malformed TOML: {error}") from None
    project = _dict(data.get("project"))
    dependencies = [
        dep
        for dep in (_pep508(item, "runtime") for item in _list(project.get("dependencies")))
        if dep
    ]
    optional = project.get("optional-dependencies")
    if isinstance(optional, dict):
        for extra, items in optional.items():
            dependencies.extend(
                dep for dep in (_pep508(i, f"extra:{extra}") for i in _list(items)) if dep
            )
    groups = data.get("dependency-groups")
    if isinstance(groups, dict):
        for group, items in groups.items():
            dependencies.extend(
                dep for dep in (_pep508(i, f"group:{group}") for i in _list(items)) if dep
            )
    tool = _dict(data.get("tool"))
    poetry = _dict(tool.get("poetry"))
    poetry_dependencies = poetry.get("dependencies")
    if isinstance(poetry_dependencies, dict):
        for name, spec in poetry_dependencies.items():
            if name.lower() == "python":
                continue
            version = spec if isinstance(spec, str) else _string(_dict(spec).get("version"))
            dependencies.append(Dependency(name=name, version=version, scope="runtime"))
    return ManifestFacts(
        path=file.path,
        ecosystem="python",
        name=_string(project.get("name")) or _string(poetry.get("name")),
        version=_string(project.get("version")) or _string(poetry.get("version")),
        dependencies=dependencies[:MAX_DEPENDENCIES],
    )


def read_requirements(file: ContextFile) -> ManifestFacts:
    dependencies: list[Dependency] = []
    for raw in file.content.splitlines():
        line = raw.split(" #", 1)[0].strip()
        if not line or line.startswith(("#", "-", "git+", "http://", "https://")):
            continue
        dependency = _pep508(line, "runtime")
        if dependency:
            dependencies.append(dependency)
    return ManifestFacts(
        path=file.path, ecosystem="python", dependencies=dependencies[:MAX_DEPENDENCIES]
    )


def _pep508(requirement: object, scope: str) -> Dependency | None:
    if not isinstance(requirement, str):
        return None
    match = _PEP508.match(requirement)
    if match is None:
        return None
    spec = match.group(3).split(";", 1)[0].strip()
    return Dependency(name=match.group(1), version=spec or None, scope=scope)


def _list(value: object) -> list[Any]:
    return value if isinstance(value, list) else []


def _dict(value: object) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def _string(value: object) -> str | None:
    return value if isinstance(value, str) and value else None
