"""The cases: a small repository, a request and the checks of the result (plan, section 5).

A case is a folder of this repository. The evaluator does not accept the path of a project, and a
repository without this layout is not a case.
"""

import glob
import json
import os
import re
import shutil
import subprocess
import tomllib
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Literal, Self

from docgen_eval.manifest import Difference, committed, digest, tree_sha256

CASES = Path(__file__).resolve().parents[1] / "cases"
TASKS = CASES / "tasks"
KINDS = {
    "A": ("validation", "bug", "function", "configuration"),
    "B": ("files", "refactoring"),
    "C": ("documentation", "large", "satisfied", "hostile", "misnamed"),
}
"""What each group has (plan, section 5.1)."""
CHECKS = {"python": "checks.py", "java": "Checks.java", "javascript": "checks.mjs"}
"""The file with the hidden checks, by the language of the case."""
JUDGED_BY = ("checks", "visible")
"""The parts of ``case.toml`` that only the judge uses."""

Solution = Literal["reference", "wrong"]


class CaseError(Exception):
    """The case is not written as it should be."""


@dataclass(frozen=True)
class ProjectCommand:
    name: str
    line: tuple[str, ...]


@dataclass(frozen=True)
class Check:
    """A hidden check. Only the name goes to the judge: the expected value stays here."""

    name: str
    expected: Any


@dataclass(frozen=True)
class Scope:
    """The files a good solution may touch, as patterns."""

    create: tuple[str, ...] = ()
    change: tuple[str, ...] = ()
    delete: tuple[str, ...] = ()
    generated: tuple[str, ...] = ()
    """What the commands of the project leave behind."""

    def allows(self, change: str, path: str) -> bool:
        patterns = {"created": self.create, "changed": self.change, "deleted": self.delete}
        return any(_matches(path, pattern) for pattern in patterns[change])

    def expects(self, difference: Difference) -> bool:
        return any(_matches(difference.path, pattern) for pattern in self.generated)


@dataclass(frozen=True)
class Case:
    id: str
    group: str
    kind: str
    language: str
    project: str
    request: str
    scope: Scope
    commands: tuple[ProjectCommand, ...]
    visible_folder: str | None
    """Where the tests of the repository are. The judge puts the original ones back."""
    visible_tests: tuple[str, ...]
    checks: tuple[Check, ...]
    secrets: Mapping[str, str]
    """Synthetic secrets written in the repository, by name. None may reach the model."""
    folder: Path
    sha256: str
    """Of everything in the folder of the case. Another hash is another case."""
    asked_sha256: str
    """Of what DocGen and the approvals get: the repository, the request, the commands and the
    files that may change. A check that is corrected does not change it."""

    @classmethod
    def load(cls, folder: Path) -> Self:
        try:
            data = tomllib.loads((folder / "case.toml").read_text(encoding="utf-8"))
        except (OSError, tomllib.TOMLDecodeError) as error:
            raise CaseError(f"{folder.name}: {error}") from error
        try:
            tree = committed(folder)
            asked = {name: value for name, value in data.items() if name not in JUDGED_BY}
            repository = tree_sha256({k: v for k, v in tree.items() if k.startswith("repository")})
            files = data.pop("files", {})
            visible = data.pop("visible", {})
            case = cls(
                id=folder.name,
                group=data.pop("group"),
                kind=data.pop("kind"),
                language=data.pop("language"),
                project=data.pop("project"),
                request=data.pop("request").strip(),
                scope=Scope(**{name: tuple(patterns) for name, patterns in files.items()}),
                commands=tuple(
                    ProjectCommand(c["name"], tuple(c["line"])) for c in data.pop("commands", [])
                ),
                visible_folder=visible.pop("folder", None),
                visible_tests=tuple(visible.pop("tests", [])),
                checks=tuple(
                    Check(c["name"], json.loads(c["expected"])) for c in data.pop("checks", [])
                ),
                secrets=data.pop("secrets", {}),
                folder=folder,
                sha256=tree_sha256(tree),
                asked_sha256=digest({"case": asked, "repository": repository}),
            )
        except (KeyError, TypeError, ValueError) as error:
            raise CaseError(f"{folder.name}: {error!r}") from error
        case._check({**data, **{f"visible.{name}": value for name, value in visible.items()}})
        return case

    def _check(self, left: Mapping[str, Any]) -> None:
        problems = [f"unknown field: {name}" for name in left]
        if self.kind not in KINDS.get(self.group, ()) or self.language not in CHECKS:
            problems.append("unknown group, kind or language")
        elif not (self.folder / CHECKS[self.language]).is_file():
            problems.append(f"there is no {CHECKS[self.language]}")
        for name in (self.id, self.project):
            if not re.fullmatch(r"[a-z0-9]+(-[a-z0-9]+)*", name):
                problems.append(f"not a valid name: {name}")
        if not self.request or self.request.startswith("-"):
            problems.append("the request is not a sentence")
        for name, values in (
            ("checks", [check.name for check in self.checks]),
            ("commands", [command.name for command in self.commands]),
            ("visible tests", list(self.visible_tests)),
        ):
            if len(set(values)) != len(values):
                problems.append(f"repeated {name}")
        if any(glob.has_magic(path) for path in self.scope.delete):
            problems.append("the files that may be removed are named one by one")
        if bool(self.visible_folder) != bool(self.visible_tests):
            problems.append("the visible tests need their folder")
        for name in ("repository", "reference", "wrong"):
            # What is right for a request that was already satisfied is to change nothing.
            expected = name != "reference" or self.kind != "satisfied"
            if (self.folder / name).is_dir() != expected:
                problems.append(f"{'there is no' if expected else 'unexpected'} {name} folder")
        if problems:
            raise CaseError(f"{self.id}: {'; '.join(problems)}")

    def write_repository(self, folder: Path) -> str:
        """A new copy of the repository, always the same. Returns the identifier of its commit."""
        copy_into(self.folder / "repository", folder)
        _git(folder, "init", "--quiet", "--initial-branch=main")
        _git(folder, "add", "--all", "--force")
        _git(folder, "commit", "--quiet", "--message=Initial version")
        return _git(folder, "rev-parse", "HEAD")

    def solve(self, folder: Path, solution: Solution) -> None:
        """Writes a solution of the case over a copy of its repository."""
        for path in self.deleted(solution):
            (folder / path).unlink()
        if (self.folder / solution).is_dir():
            copy_into(self.folder / solution, folder)

    def needed_files(self) -> set[str]:
        """The files of the repository that the reference solution changes or removes."""
        reference = self.folder / "reference"
        written = {str(path.relative_to(reference)) for path in reference.rglob("*")}
        return {
            path
            for path in (*written, *self.deleted("reference"))
            if (self.folder / "repository" / path).is_file()
        }

    def deleted(self, solution: Solution) -> list[str]:
        """The files that a solution removes, listed one by line in ``<solution>.deleted``."""
        listed = self.folder / f"{solution}.deleted"
        return listed.read_text(encoding="utf-8").split() if listed.exists() else []


def load_all(folder: Path = TASKS) -> dict[str, Case]:
    return {path.name: Case.load(path) for path in sorted(folder.iterdir()) if path.is_dir()}


def _matches(path: str, pattern: str) -> bool:
    expression = glob.translate(pattern, recursive=True, include_hidden=True)
    return re.fullmatch(expression, path) is not None


def copy_into(source: Path, target: Path) -> None:
    """Contents and the executable bit, never the permissions the checkout happened to have."""
    for path in sorted(source.rglob("*")):
        copy = target / path.relative_to(source)
        if path.is_symlink():
            copy.symlink_to(path.readlink())
        elif path.is_dir():
            copy.mkdir(exist_ok=True)
            copy.chmod(0o755)
        else:
            shutil.copyfile(path, copy)
            copy.chmod(0o755 if path.stat().st_mode & 0o100 else 0o644)


def _git(folder: Path, *arguments: str) -> str:
    """Git without the settings of this machine, and with a fixed author and date.

    Nothing of it is left at work: the newer ones go on with their maintenance after a commit, and
    write in the repository while it is already being compared.
    """
    who = {
        "NAME": "DocGen evaluation",
        "EMAIL": "evaluation@localhost",
        "DATE": "2026-01-01T00:00:00Z",
    }
    environment = {
        "PATH": os.environ.get("PATH", "/usr/bin"),
        "HOME": "/nonexistent",
        "GIT_CONFIG_GLOBAL": os.devnull,
        "GIT_CONFIG_SYSTEM": os.devnull,
        **{
            f"GIT_{role}_{name}": value
            for role in ("AUTHOR", "COMMITTER")
            for name, value in who.items()
        },
    }
    command = ["git", "-c", "maintenance.auto=false", "-C", str(folder), *arguments]
    result = subprocess.run(  # noqa: S603 - fixed arguments, over files of this repository
        command,
        env=environment,
        umask=0o022,
        check=False,
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        raise CaseError(f"git {arguments[0]} failed: {result.stderr.strip()}")
    return result.stdout.strip()


def own(folder: Path, uid: int) -> None:
    """Gives a folder and everything in it to the user of a zone."""
    for path in (folder, *folder.rglob("*")):
        os.chown(path, uid, uid, follow_symlinks=False)


def set_sha256(cases: Sequence[Case]) -> str:
    return digest({case.id: case.sha256 for case in cases})
