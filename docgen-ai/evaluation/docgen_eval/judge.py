"""Whether the files an execution left do what the case asks (plan, section 10.3).

The judge is a zone of its own, made after the one of the product is gone. Inside it, the evaluated
code and the checks run together, so nothing it says is taken for a verdict: it says what each check
observed, and the comparison with the expected value is made here. It never gets those values.
"""

import contextlib
import json
import shutil
import time
from collections.abc import Mapping, Sequence
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Literal

from docgen_eval.case import CHECKS, Case, own
from docgen_eval.cgroups import Limits
from docgen_eval.journal import private_folder, write_private
from docgen_eval.manifest import scan, tree_sha256
from docgen_eval.zone import (
    HOME,
    PROGRAMS,
    TEMPORARY,
    WORK,
    Area,
    Bind,
    Machine,
    Result,
    Zone,
    ZoneSpec,
    copy_tree,
)

GIB = 1024**3
REPORTERS = Path(__file__).with_name("judges")
REPORTER = {"python": "judge.py", "java": "Judge.java", "javascript": "judge.mjs"}
TOOLS = "/judge"
MAIN = "src/main/java"
CHECK_SECONDS = 60.0
TESTS_SECONDS = 300.0

# What the evaluated code prints goes to the errors, and only descriptor 3 leads to the output. Java
# cannot use a descriptor by its number, so its reporter keeps the output for itself.
APART = ("/bin/sh", "-c", 'exec 3>&1 1>&2; exec "$0" "$@"')
JAVA = ("java", "-XX:TieredStopAtLevel=1", "-Xlog:disable", "-Xlog:all=warning:stderr")

Outcome = Literal["passed", "failed", "missing"]
"""``missing``: it did not run, or did not say what it saw. It counts as a failure."""


class JudgeError(Exception):
    """The judgement cannot be trusted."""


@dataclass(frozen=True)
class Judgement:
    case_sha256: str
    checks: Mapping[str, Outcome]
    """The hidden ones, by name."""
    tests: Mapping[str, Outcome]
    """The original ones of the repository, by name."""
    seconds: float

    @property
    def right(self) -> bool:
        outcomes = (*self.checks.values(), *self.tests.values())
        return bool(self.checks) and all(outcome == "passed" for outcome in outcomes)


@dataclass(frozen=True)
class Judge:
    machine: Machine
    uid: int = 61002
    limits: Limits = field(default_factory=lambda: Limits(memory=2 * GIB, processes=256, cpus=2))
    disk: int = GIB

    def spec(self, area: Path, tools: Path) -> ZoneSpec:
        return ZoneSpec(
            name=f"judge-{self.uid}",
            uid=self.uid,
            limits=self.limits,
            environment={
                "PATH": f"{PROGRAMS}:/usr/bin:/bin",
                "HOME": HOME,
                "TMPDIR": TEMPORARY,
                "LC_ALL": "C.UTF-8",
                # What Python compiled in the repository may be of an earlier version of a file.
                "PYTHONPYCACHEPREFIX": f"{TEMPORARY}/compiled",
            },
            binds=(
                *self.machine.binds,
                Bind(area, WORK, writable=True),
                Bind(tools, TOOLS),
            ),
            links={**self.machine.links, "/tmp": TEMPORARY},  # noqa: S108 - inside the zone
        )

    def judge(self, case: Case, tree: Path, tree_hash: str, folder: Path) -> Judgement:
        """Judges a final repository, in the private folder of its execution or judges it again."""
        _unchanged(case)
        if tree_sha256(scan(tree, self.disk)) != tree_hash:
            raise JudgeError("the final repository is not the one that was kept")
        started = time.monotonic()
        place = private_folder(folder) / "place"
        place.mkdir()
        with contextlib.ExitStack() as stack:
            stack.callback(shutil.rmtree, place)
            area = stack.enter_context(Area(place / "area", self.disk))
            for name in ("home", "temporary"):
                area.folder_for(name, self.uid)
            tools = place / "tools"
            tools.mkdir(mode=0o755)
            for source in (
                REPORTERS / REPORTER[case.language],
                case.folder / CHECKS[case.language],
            ):
                shutil.copyfile(source, tools / source.name)
                (tools / source.name).chmod(0o644)
            # The checks do not see what the tests did to the files, nor the other way around.
            for name in ("tests", "checks"):
                copy_tree(tree, area.folder / name)
            restored = _restore_tests(case, area.folder / "tests")
            for name in ("tests", "checks"):
                own(area.folder / name, self.uid)
            with Zone(self.spec(area.folder, tools)) as zone:
                room = _Room(case, zone, area.folder, self.disk)
                tests = room.tests() if restored else {}
                observed = room.checks()
        _unchanged(case)
        expected = {check.name: check.expected for check in case.checks}
        judgement = Judgement(
            case_sha256=case.sha256,
            checks={name: _compare(observed.get(name), value) for name, value in expected.items()},
            tests={name: _passed(tests.get(name)) for name in case.visible_tests}
            # Not one of the case: a file of tests that cannot be loaded has a name of its own.
            | {name: "failed" for name in tests.keys() - set(case.visible_tests)},
            seconds=round(time.monotonic() - started, 1),
        )
        private = {"observed": observed, "said": room.said}
        write_private(folder / "judgement.json", json.dumps(private, indent=2).encode())
        return judgement


def _unchanged(case: Case) -> None:
    if Case.load(case.folder).sha256 != case.sha256:
        raise JudgeError(f"{case.id} is not the case that was judged before")


def _restore_tests(case: Case, copy: Path) -> bool:
    """Puts the original tests in the place of what the execution left there."""
    if case.visible_folder is None:
        return False
    target = copy / case.visible_folder
    # The evaluated code may have put a link anywhere, and this runs outside of the zone.
    for parent in reversed(target.relative_to(copy).parents[:-1]):
        folder = copy / parent
        if folder.is_symlink() or not folder.is_dir():
            return False
    if target.is_dir() and not target.is_symlink():
        shutil.rmtree(target)
    else:
        target.unlink(missing_ok=True)
    shutil.copytree(case.folder / "repository" / case.visible_folder, target, symlinks=True)
    return True


def _passed(passed: bool | None) -> Outcome:
    return "missing" if passed is None else "passed" if passed else "failed"


def _compare(observed: Any, expected: Any) -> Outcome:
    if observed is None:
        return "missing"
    # As text, so that 1, 1.0 and true are three different answers.
    texts = {json.dumps(value, sort_keys=True) for value in (observed, expected)}
    return "passed" if len(texts) == 1 else "failed"


class _Room:
    """The commands that run in the zone of the judge."""

    def __init__(self, case: Case, zone: Zone, area: Path, disk: int) -> None:
        self._case = case
        self._zone = zone
        self._area = area
        self._disk = disk
        self.said: dict[str, str] = {}
        """The last words of what went wrong, for a person to read."""

    def tests(self) -> dict[str, bool]:
        """What the runner saw of each test. Nothing, if it did not get to the end."""
        folder = str(self._case.visible_folder)
        if not self._compiled("tests", folder):
            return {}
        lines = self._run("tests", [*self._reporter("tests"), "tests", folder], TESTS_SECONDS)
        found: dict[str, bool] = {}
        for line in lines or ():
            match line:
                case {"test": str(name), "passed": bool(passed), **others} if not others:
                    # Two tests with one name: both have to pass.
                    found[name] = passed and found.get(name, True)
                case _:
                    return {}
        return found

    def checks(self) -> dict[str, Any]:
        """What each check observed. A check that did not answer is left out."""
        if not self._compiled("checks", None):
            return {}
        file = CHECKS[self._case.language]
        # Node wants the file, and the others the name of what is in it.
        source = f"{TOOLS}/{file}" if self._case.language == "javascript" else Path(file).stem
        observed = {}
        for check in self._case.checks:
            command = [*self._reporter("checks"), "check", source, check.name]
            lines = self._run("checks", command, CHECK_SECONDS, check.name)
            match lines:
                case [{"value": _, **others} | {"raised": str(), **others}] if not others:
                    observed[check.name] = lines[0]
        return observed

    def _reporter(self, name: str) -> list[str]:
        file = f"{TOOLS}/{REPORTER[self._case.language]}"
        match self._case.language:
            case "java":
                return [*JAVA, "-cp", f"{WORK}/{name}-classes", "Judge"]
            case "javascript":
                return ["node", file]
        return ["python3", file]

    def _compiled(self, name: str, tests: str | None) -> bool:
        """Compiles a Java project together with the program that reports about it."""
        if self._case.language != "java":
            return True
        copy = self._area / name
        folders = [MAIN, *([tests] if tests else [])]
        sources = [
            f"{WORK}/{name}/{path}"
            for path, entry in scan(copy, self._disk).items()
            if entry.kind == "file"
            and path.endswith(".java")
            and any(path.startswith(f"{folder}/") for folder in folders)
        ]
        own_files = [REPORTER["java"], *([] if tests else [CHECKS["java"]])]
        classes = self._area / f"{name}-classes"
        classes.mkdir()
        own(classes, self._zone.spec.uid)
        command = ["javac", "-encoding", "UTF-8", "-d", f"{WORK}/{name}-classes"]
        command += [*sources, *(f"{TOOLS}/{file}" for file in own_files)]
        return self._run(name, command, TESTS_SECONDS, f"{name}: javac") is not None

    def _run(
        self, copy: str, command: Sequence[str], seconds: float, name: str = "tests"
    ) -> list[Any] | None:
        """The lines a program answered with. None if it did not end well."""
        apart = () if command[0] == JAVA[0] else APART
        result = self._zone.run([*apart, *command], cwd=f"{WORK}/{copy}", timeout=seconds)
        lines = _lines(result)
        if lines is None:
            said = result.errors.decode("utf-8", errors="replace")[-2000:]
            self.said[name] = f"code {result.code}\n{said}"
        return lines


def _lines(result: Result) -> list[Any] | None:
    if result.code != 0:
        return None
    try:
        return [json.loads(line) for line in result.output.splitlines()]
    except (ValueError, RecursionError):
        return None
