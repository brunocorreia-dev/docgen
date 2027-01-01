"""Checks a release tag against the versions in the code and writes the release notes.

Usage:
  python3 infrastructure/scripts/release.py check TAG   exit 1 unless every version matches TAG
                                                        and the texts of the version exist
  python3 infrastructure/scripts/release.py notes TAG [OWNER/REPO]
                                                        print the notes of TAG's CHANGELOG entry;
                                                        with a repository, relative links point
                                                        to its files at TAG

A tag is v<MAJOR>.<MINOR>.<PATCH>, optionally followed by a pre-release suffix such as -rc.1.
The suffix names a candidate of that same version: the code carries the version without it, and
its CHANGELOG entry may still have no date.
Standard library only, run from the repository root (release.yml).
"""

from __future__ import annotations

import re
import sys
import tomllib
import xml.etree.ElementTree as ElementTree  # the repository's own POMs, read in CI
from pathlib import Path

TAG = re.compile(r"^v(?P<version>\d+\.\d+\.\d+)(?P<pre>-[0-9A-Za-z.-]+)?$")
POM = "{http://maven.apache.org/POM/4.0.0}"


def pom_versions(root: Path) -> dict[str, str]:
    versions = {}
    # The repository's own POMs, not input from outside: S314 does not apply.
    project = ElementTree.parse(root / "pom.xml").getroot()  # noqa: S314
    versions["pom.xml"] = project.findtext(f"{POM}version", "")
    # The list of the build, so that a module added later is checked too.
    for module in (element.text or "" for element in project.iterfind(f"{POM}modules/{POM}module")):
        pom = ElementTree.parse(root / module / "pom.xml").getroot()  # noqa: S314
        parent = pom.find(f"{POM}parent")
        version = "" if parent is None else parent.findtext(f"{POM}version", "")
        versions[f"{module}/pom.xml (parent)"] = version
    return versions


def code_versions(root: Path) -> dict[str, str]:
    versions = pom_versions(root)
    pyproject = tomllib.loads((root / "docgen-ai/pyproject.toml").read_text(encoding="utf-8"))
    versions["docgen-ai/pyproject.toml"] = pyproject["project"]["version"]
    lock = tomllib.loads((root / "docgen-ai/uv.lock").read_text(encoding="utf-8"))
    locked = [entry for entry in lock["package"] if entry["name"] == pyproject["project"]["name"]]
    versions["docgen-ai/uv.lock"] = locked[0]["version"] if locked else ""
    engine = (root / "docgen-ai/src/docgen_ai/__init__.py").read_text(encoding="utf-8")
    match = re.search(r'^ENGINE_VERSION = "([^"]+)"', engine, re.MULTILINE)
    versions["ENGINE_VERSION"] = match.group(1) if match else ""
    return versions


def changelog_entry(root: Path, version: str) -> str:
    text = (root / "CHANGELOG.md").read_text(encoding="utf-8")
    heading = re.compile(rf"^## \[{re.escape(version)}\][^\n]*\n", re.MULTILINE)
    start = heading.search(text)
    if start is None:
        return ""
    following = re.compile(r"^## \[", re.MULTILINE).search(text, start.end())
    end = following.start() if following else len(text)
    # Link definitions at the end of the file belong to no entry.
    body = re.sub(r"^\[[^\]]+\]: \S+\s*$", "", text[start.end() : end], flags=re.MULTILINE)
    return body.strip()


def changelog_date(root: Path, version: str) -> str:
    text = (root / "CHANGELOG.md").read_text(encoding="utf-8")
    heading = rf"^## \[{re.escape(version)}\] - (\d{{4}}-\d{{2}}-\d{{2}})$"
    match = re.search(heading, text, re.MULTILINE)
    return match.group(1) if match else ""


def notes_pages(version: str) -> list[str]:
    """The notes written for who uses the version, in the two languages."""
    return [f"docs/releases/{version}.md", f"docs/releases/{version}.pt-BR.md"]


def check(root: Path, tag: str) -> list[str]:
    match = TAG.match(tag)
    if match is None:
        return [f"tag {tag!r} is not v<MAJOR>.<MINOR>.<PATCH>[-<pre-release>]"]
    version = match.group("version")
    problems = [
        f"{where} is {found!r}, the tag names {version!r}"
        for where, found in code_versions(root).items()
        if found != version
    ]
    if not changelog_entry(root, version):
        problems.append(f"CHANGELOG.md has no entry '## [{version}]'")
    elif not match.group("pre") and not changelog_date(root, version):
        problems.append(f"CHANGELOG.md: the entry '## [{version}]' has no date")
    problems += [
        f"{page} does not exist" for page in notes_pages(version) if not (root / page).is_file()
    ]
    return problems


def notes(root: Path, tag: str, repository: str = "") -> str:
    match = TAG.match(tag)
    if match is None:
        raise SystemExit(f"tag {tag!r} is not a release tag")
    entry = changelog_entry(root, match.group("version"))
    if not entry:
        # A release page without notes says nothing about what changed: stop instead.
        raise SystemExit(f"CHANGELOG.md has no entry '## [{match.group('version')}]'")
    if repository:
        # A release page resolves no relative link: point them to the files of this tag.
        base = f"https://github.com/{repository}/blob/{tag}/"
        entry = re.sub(r"\]\((?![a-z]+:|#)", f"]({base}", entry)
    candidate = ""
    if match.group("pre"):
        candidate = (
            f"**Versão candidata ({tag}).** Serve para testar a versão "
            f"{match.group('version')} antes da publicação final.\n\n"
        )
    return candidate + entry + "\n"


def main(argv: list[str]) -> int:
    if not (
        (argv[1:2] == ["check"] and len(argv) == 3)
        or (argv[1:2] == ["notes"] and len(argv) in (3, 4))
    ):
        print(__doc__, file=sys.stderr)
        return 64
    root = Path.cwd()
    if argv[1] == "notes":
        sys.stdout.write(notes(root, argv[2], argv[3] if len(argv) == 4 else ""))
        return 0
    problems = check(root, argv[2])
    for problem in problems:
        print(f"release: {problem}", file=sys.stderr)
    if not problems:
        print(f"release: {argv[2]} matches the versions in the code")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
