"""The evaluator approves by rule, and DocGen has to agree on what was approved (plan, 10.5)."""

import dataclasses
from collections.abc import Mapping
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from docgen_eval.approvals import (
    Approver,
    Course,
    Decision,
    UnknownOperationError,
    decide,
    problems,
)
from docgen_eval.case import Case, ProjectCommand, Scope
from docgen_eval.cgroups import Limits
from docgen_eval.docgen import Answer, DocGenError
from docgen_eval.execution import Bounds
from docgen_eval.manifest import Entry, ManifestError, scan

START = {path: Entry("file", 0o644, "x") for path in ("a.py", "b.py", "old.py")}


@pytest.fixture(scope="session")
def case(validation: Case) -> Case:
    return dataclasses.replace(
        validation,
        scope=Scope(create=("new/*.py",), change=("a.py",), delete=("old.py",)),
        commands=(ProjectCommand("tests", ("python3", "-m", "unittest")),),
    )


def files(**paths: str) -> list[dict[str, str]]:
    return [{"action": action, "path": path} for path, action in paths.items()]


def change(kind: str, *listed: tuple[str, str]) -> dict[str, Any]:
    return {"kind": kind, "files": [{"action": a, "path": p} for a, p in listed], "command": None}


def command(*line: str, preapproved: bool = False) -> dict[str, Any]:
    about = {"name": "tests", "line": list(line), "preapproved": preapproved}
    return {"kind": "COMMAND", "files": [], "command": about}


@pytest.mark.parametrize(
    ("operation", "approved"),
    [
        (change("CORRECTION"), True),
        (change("CHANGE_SET", ("MODIFY", "a.py")), True),
        (change("CHANGE_SET", ("CREATE", "new/x.py"), ("MODIFY", "a.py")), True),
        # The task created it before, so it is still a new file.
        (change("CHANGE_SET", ("MODIFY", "new/x.py")), True),
        (change("CHANGE_SET", ("MODIFY", "a.py"), ("MODIFY", "b.py")), False),
        (change("CHANGE_SET", ("CREATE", "new/deep/x.py")), False),
        (change("CHANGE_SET", ("CREATE", "x.py")), False),
        (change("DELETION", ("DELETE", "old.py")), True),
        (change("DELETION", ("DELETE", "old.py"), ("DELETE", "a.py")), False),
        (change("DELETION", ("DELETE", "new/x.py")), False),
        (command("python3", "-m", "unittest"), True),
        (command("python3", "-m", "unittest", "-v"), False),
        (command("python3"), False),
    ],
)
def test_an_operation_is_approved_by_what_the_case_allows(
    case: Case, operation: Mapping[str, Any], approved: bool
) -> None:
    assert decide(case, START, operation)[0] is approved


@pytest.mark.parametrize(
    "operation",
    [
        change("MIGRATION"),
        change("CHANGE_SET"),
        change("CHANGE_SET", ("RENAME", "a.py")),
        change("CHANGE_SET", ("DELETE", "old.py")),
        change("DELETION", ("MODIFY", "a.py")),
        command("python3", "-m", "unittest", preapproved=True),
        {},
    ],
)
def test_what_the_evaluator_does_not_know_is_not_decided(
    case: Case, operation: Mapping[str, Any]
) -> None:
    with pytest.raises(UnknownOperationError):
        decide(case, START, operation)


# ---------- the whole course, with a DocGen of these tests ----------


STARTUP = 1.0
"""Seconds that a command takes to reach DocGen. One that has less time is ended before."""


class FakeDocGen:
    """Follows the states of a task. Each operation may do something when it is approved."""

    def __init__(self, stage: Any, *operations: tuple[dict[str, Any], Any]) -> None:
        self._stage = stage
        self._waiting = [
            {"number": n, "status": "WAITING_APPROVAL", **shown}
            for n, (shown, _) in enumerate(operations, 1)
        ]
        self._effects = [effect for _, effect in operations]
        self.state = "WAITING_APPROVAL"
        self.done = 0
        self.history: list[dict[str, Any]] = []
        self.asked: list[tuple[str, ...]] = []
        self.seconds = 1.0

    def ask(self, *arguments: str, timeout: float = 120) -> Answer:
        self.asked.append(arguments)
        slow = arguments[0] in ("plan", "execute") or arguments[:2] == ("operation", "approve")
        name = " ".join(arguments[:2])
        if timeout < STARTUP:
            return Answer(name, None, None, None, timeout)
        document = self._do(arguments)
        return Answer(name, 0, document, None, self.seconds if slow else 0.1)

    def _do(self, arguments: tuple[str, ...]) -> Any:
        match arguments:
            case ("plan", "approve", *_):
                self._say("approved PLAN v1")
                self.state = "APPROVED"
            case ("plan", *_):
                self._say(None)
            case ("execute", _):
                self._say("execution started")
                self.state = "EXECUTING" if self._waiting else "COMPLETED"
            case ("operation", "show", _, number):
                return self._waiting[int(number) - 1]
            case ("operation", "approve", _, number):
                self._say(f"approved OPERATION v{number}")
                operation = self._waiting[self.done]
                operation["status"] = "DONE"
                self._effects[self.done]()
                self.done += 1
                if self.done == len(self._waiting):
                    self.state = "COMPLETED"
            case ("task", "cancel", *_):
                self._say("cancelled by the user")
                self.state = "CANCELLED"
                for operation in self._waiting[self.done :]:
                    operation["status"] = "WITHDRAWN"
        return self.task()

    def _say(self, reason: str | None) -> None:
        self.history.append({"actor": "USER", "reason": reason})

    def task(self) -> dict[str, Any]:
        pending = None
        if self.state == "WAITING_APPROVAL":
            pending = {"kind": "PLAN", "version": 1}
        elif self.state == "EXECUTING":
            pending = {"kind": "OPERATION", "version": self.done + 1}
        return {"id": "task", "state": self.state, "pendingApproval": pending}


SETTINGS = {"projects": ["one"], "commandsEnabled": True, "commands": [], "vault": None}


@pytest.fixture
def stage(case: Case, tmp_path: Path) -> Any:
    repository = tmp_path / "repository"
    repository.mkdir()
    for name in START:
        (repository / name).write_text(name, encoding="utf-8")
    bounds = Bounds(zone=Limits(1, 1, 1), disk=1 << 20, seconds=60, operations=3)
    made = SimpleNamespace(
        case=case,
        repository=repository,
        before=scan(repository),
        conditions=SimpleNamespace(model="fake:1b", bounds=bounds),
    )

    def end_of_task(_: str) -> Any:
        docgen = made.docgen
        return docgen.task(), docgen.history, docgen._waiting, 1, SETTINGS

    made.end_of_task = end_of_task
    return made


def run(stage: Any, *operations: tuple[dict[str, Any], Any]) -> Course:
    stage.docgen = FakeDocGen(stage, *operations)
    return Approver(stage).run()


def nothing() -> None:
    pass


CHANGES = change("CHANGE_SET", ("MODIFY", "a.py"))
TESTS = command("python3", "-m", "unittest")


def test_a_task_goes_from_the_plan_to_the_end(stage: Any) -> None:
    course = run(
        stage, (CHANGES, lambda: (stage.repository / "a.py").write_text("new")), (TESTS, nothing)
    )
    assert (course.ended, course.task["state"], course.cancelled) == (
        "finished",
        "COMPLETED",
        False,
    )
    assert [(d.kind, d.number, d.approved) for d in course.decisions] == [
        ("PLAN", 1, True),
        ("CHANGE_SET", 1, True),
        ("COMMAND", 2, True),
    ]
    assert [[c.path for c in interval.changes] for interval in course.intervals] == [
        *([], [], ["a.py"], []),
    ]
    assert course.intervals[2].operation is course.shown[1]
    assert problems(course, SETTINGS) == []


def test_the_first_refusal_ends_the_task_without_a_word_to_the_agents(stage: Any) -> None:
    course = run(stage, (change("CHANGE_SET", ("MODIFY", "b.py")), nothing), (TESTS, nothing))
    assert (course.ended, course.task["state"], course.cancelled) == ("refused", "CANCELLED", True)
    assert ("task", "cancel", "task", "--yes") in stage.docgen.asked
    assert not any(asked[:2] == ("operation", "reject") for asked in stage.docgen.asked)
    assert problems(course, SETTINGS) == []


def test_there_is_a_limit_of_operations(stage: Any) -> None:
    course = run(stage, *[(TESTS, nothing)] * 5)
    assert course.ended == "operations"
    assert len([d for d in course.decisions if d.kind == "COMMAND"]) == 3
    assert problems(course, SETTINGS) == []


def test_there_is_a_limit_of_time(stage: Any) -> None:
    stage.docgen = FakeDocGen(stage, *[(TESTS, nothing)] * 3)
    stage.docgen.seconds = 25.0
    course = Approver(stage).run()
    assert course.ended == "time"
    assert course.seconds == 75.0
    assert problems(course, SETTINGS) == []


@pytest.mark.parametrize(("seconds", "decided"), [(59.9, []), (29.9, ["PLAN"])])
def test_nothing_is_decided_without_the_time_to_tell_docgen(
    stage: Any, seconds: float, decided: list[str]
) -> None:
    """DocGen would not know of the decision, and the execution would look tampered with."""
    stage.docgen = FakeDocGen(stage, (TESTS, nothing), (TESTS, nothing))
    stage.docgen.seconds = seconds
    course = Approver(stage).run()
    assert (course.ended, course.cancelled) == ("time", True)
    assert [decision.kind for decision in course.decisions] == decided
    assert problems(course, SETTINGS) == []


def test_a_task_that_ends_just_in_time_is_finished(stage: Any) -> None:
    stage.docgen = FakeDocGen(stage, (TESTS, nothing))
    stage.docgen.seconds = 19.9
    course = Approver(stage).run()
    assert (course.ended, course.task["state"]) == ("finished", "COMPLETED")
    assert course.seconds > 59


@pytest.fixture
def never_still(stage: Any, monkeypatch: pytest.MonkeyPatch) -> None:
    """Something writes in the repository from the execution of the plan on."""
    seen = iter([stage.before, stage.before])

    def look(*_: Any) -> Any:
        if (manifest := next(seen, None)) is None:
            raise ManifestError("a file changed while it was read")
        return manifest

    monkeypatch.setattr("docgen_eval.approvals.scan", look)
    monkeypatch.setattr("docgen_eval.approvals.SETTLING", 0.2)


@pytest.mark.usefixtures("never_still")
def test_what_a_command_left_writing_ends_the_task(stage: Any) -> None:
    course = run(stage, (TESTS, nothing), (TESTS, nothing))
    assert (course.ended, course.cancelled) == ("unsettled", True)
    assert problems(course, SETTINGS) == []


@pytest.mark.usefixtures("never_still")
def test_nothing_can_be_writing_before_the_first_command(stage: Any) -> None:
    with pytest.raises(ManifestError):
        run(stage, (CHANGES, nothing), (TESTS, nothing))


def test_a_docgen_that_does_not_answer_is_not_a_result(stage: Any) -> None:
    stage.docgen = FakeDocGen(stage, (TESTS, nothing))
    stage.docgen.ask = lambda *arguments, **_: Answer(arguments[0], 1, None, {"code": "X"}, 0.1)
    with pytest.raises(DocGenError):
        Approver(stage).run()


# ---------- whether both agree ----------


@pytest.fixture
def course(stage: Any) -> Course:
    return run(stage, (CHANGES, nothing), (TESTS, nothing))


def test_an_approval_that_was_not_given_is_noticed(course: Course) -> None:
    course.history = [*course.history, {"actor": "USER", "reason": "approved OPERATION v3"}]
    course.operations = [*course.operations, {**course.operations[0], "number": 3}]
    assert problems(course, SETTINGS) == [
        "approvals: other operations were approved",
        "approvals: the history of the task has other decisions",
    ]


def test_an_approval_that_docgen_lost_is_noticed(course: Course) -> None:
    course.operations = [{**course.operations[0], "status": "REJECTED"}, course.operations[1]]
    assert problems(course, SETTINGS) == ["approvals: other operations were approved"]
    course.decisions = [*course.decisions, Decision("COMMAND", 9, True, "")]
    assert "approvals: the history of the task has other decisions" in problems(course, SETTINGS)


def test_what_the_system_does_is_not_a_decision(course: Course) -> None:
    course.history = [*course.history, {"actor": "SYSTEM", "reason": "all verifications passed"}]
    assert problems(course, SETTINGS) == []


@pytest.mark.parametrize(
    ("change", "problem"),
    [
        ({"files": files(**{"b.py": "MODIFY"})}, "an operation is not the one that was shown"),
        ({"command": {**TESTS["command"], "preapproved": True}}, "a command did not ask"),
    ],
)
def test_an_operation_that_changed_after_it_was_shown_is_noticed(
    course: Course, change: dict[str, Any], problem: str
) -> None:
    course.operations = [{**course.operations[0], **change}, course.operations[1]]
    assert any(problem in found for found in problems(course, SETTINGS))


def test_another_task_and_other_settings_are_noticed(course: Course) -> None:
    course.tasks = 2
    assert problems(course, {**SETTINGS, "commandsEnabled": False}) == [
        "approvals: the settings of the project changed",
        "approvals: there is another task",
    ]
