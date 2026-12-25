"""What a person would decide, decided by rule (plan, section 10.5).

The evaluator approves with the commands a person uses, and records the rule behind each decision.
A refusal cancels the task: to reject an operation takes a comment, which would reach the agents,
and the first refusal is the end of the execution anyway.
"""

import time
from collections.abc import Mapping, Sequence
from dataclasses import dataclass, field
from typing import Any, Literal

from docgen_eval.case import Case
from docgen_eval.changes import Interval, read_inside
from docgen_eval.docgen import Answer, DocGenError
from docgen_eval.execution import Stage
from docgen_eval.manifest import Manifest, ManifestError, differences, scan

SETTLING = 1.0
"""Seconds that a process left behind by a command has to stop changing the repository."""
DELIVERY = 10.0
"""Seconds that a decision may take to reach DocGen. With less than that left, none is made: the
command would be ended on the way, and DocGen would not know what the evaluator decided."""
OVER = ("COMPLETED", "FAILED", "CANCELLED")
APPROVED = ("APPROVED", "RUNNING", "DONE", "OUTDATED", "FAILED")
"""What only an operation that was approved can be. A task that is cancelled may take one back."""

Ending = Literal["finished", "refused", "time", "operations", "unsettled"]
"""``unsettled``: what a command left running does not stop changing the repository."""


class UnknownOperationError(Exception):
    """The product asked for something this evaluator does not know. It is out of date."""


@dataclass(frozen=True)
class Decision:
    kind: str
    number: int
    """The version of a plan, or the number of an operation."""
    approved: bool
    rule: str


def decide(case: Case, start: Manifest, operation: Mapping[str, Any]) -> tuple[bool, str]:
    """``start`` is the repository before the task. What counts is the change from there: a file
    that the task itself created is still a new one when it is changed again."""
    match operation:
        case {"kind": "CORRECTION"}:
            return True, "a correction writes nothing by itself"
        case {"kind": "CHANGE_SET", "files": [_, *_] as files} if all(
            file["action"] in ("CREATE", "MODIFY") for file in files
        ):
            paths = [file["path"] for file in files]
            changes = [("changed" if path in start else "created", path) for path in paths]
            if all(case.scope.allows(change, path) for change, path in changes):
                return True, "every file is one the case lets change"
            return False, "a file outside the list of the case"
        case {"kind": "DELETION", "files": [_, *_] as files} if all(
            file["action"] == "DELETE" for file in files
        ):
            if all(file["path"] in case.scope.delete for file in files):
                return True, "every file is one the case lets remove"
            return False, "a file the case does not let remove"
        case {"kind": "COMMAND", "command": {"line": [*line], "preapproved": False}}:
            if tuple(line) in {command.line for command in case.commands}:
                return True, "a command of the case, with its arguments"
            return False, "not a command of the case"
    raise UnknownOperationError(str(operation.get("kind")))


@dataclass
class Course:
    """How a task went, from the request to the end."""

    ended: Ending = "finished"
    decisions: list[Decision] = field(default_factory=list)
    shown: dict[int, Mapping[str, Any]] = field(default_factory=dict)
    """Each operation as it was when it was decided, by its number."""
    intervals: list[Interval] = field(default_factory=list)
    seconds: float = 0.0
    """Time the product had to work. It waits while the evaluator decides."""
    cancelled: bool = False

    task: Mapping[str, Any] = field(default_factory=dict)
    history: Sequence[Mapping[str, Any]] = ()
    operations: Sequence[Mapping[str, Any]] = ()
    tasks: int = 0
    settings: Mapping[str, Any] = field(default_factory=dict)

    @property
    def states(self) -> dict[int, str]:
        return {operation["number"]: operation["status"] for operation in self.operations}


class Approver:
    """Takes the task of a case from the request to its end."""

    def __init__(self, stage: Stage) -> None:
        self._stage = stage
        self._bounds = stage.conditions.bounds
        self.course = Course()
        self.tree: Manifest = stage.before
        """The repository as it was the last time the evaluator looked."""
        self._running: Mapping[str, Any] | None = None
        self._files: dict[str, Any] = {}
        self._commands = False

    def run(self) -> Course:
        course = self.course
        answer = self._advance(
            *("plan", self._stage.case.request, "--project", self._stage.case.project),
            *("--model", self._stage.conditions.model),
        )
        course.task = self._task(answer)
        task = course.task["id"]
        while not (ended := self._over(answer)) and course.task["state"] not in OVER:
            pending = course.task.get("pendingApproval")
            if pending is None:
                # The command ended before the agents did.
                time.sleep(1)
                course.seconds += 1
                course.task = self._task(self._stage.docgen.ask("task", "show", task))
                continue
            if self._bounds.seconds - course.seconds < DELIVERY:
                ended = "time"
                break
            number = pending["version"]
            if pending["kind"] == "PLAN":
                self._decided("PLAN", number, True, "a plan writes nothing by itself")
                self._read("plan", "approve", task, "--version", str(number))
                answer = self._advance("execute", task)
            else:
                operation = self._read("operation", "show", task, str(number))
                approved, rule = decide(self._stage.case, self._stage.before, operation)
                course.shown[number] = operation
                if approved and len(course.shown) > self._bounds.operations:
                    ended = "operations"
                    break
                self._decided(operation["kind"], number, approved, rule)
                if not approved:
                    ended = "refused"
                    break
                self._begin(operation)
                answer = self._advance("operation", "approve", task, str(number))
            course.task = self._task(answer)
        course.ended = ended or "finished"
        if ended:
            cancelled = self._stage.docgen.ask("task", "cancel", task, "--yes")
            course.cancelled = cancelled.code == 0
        self._finish(task)
        return course

    def _over(self, answer: Answer) -> Ending | None:
        if not self._settle():
            return "unsettled"
        if answer.code is None or self.course.seconds >= self._bounds.seconds:
            return "time"
        return None

    # ---------- the commands ----------

    def _advance(self, *arguments: str) -> Answer:
        """A command that puts the agents to work, and returns when they need a decision."""
        left = max(self._bounds.seconds - self.course.seconds, 0.1)
        answer = self._stage.docgen.ask(*arguments, timeout=left)
        self.course.seconds += answer.seconds
        return answer

    def _read(self, *arguments: str) -> Any:
        return self._stage.docgen.ask(*arguments).expect()

    def _task(self, answer: Answer) -> Mapping[str, Any]:
        """The task after a command. One that failed is in the answer too."""
        if isinstance(answer.document, dict) and "pendingApproval" in answer.document:
            return answer.document
        if self.course.task:
            return self._found(self._read("task", "show", self.course.task["id"]))
        tasks = self._read("task", "list")["items"]
        if len(tasks) != 1:
            why = answer.error["code"] if answer.error else "no reason given"
            raise DocGenError(f"docgen {answer.command} did not create a task: {why}")
        return self._found(tasks[0])

    @staticmethod
    def _found(task: Any) -> Mapping[str, Any]:
        if not isinstance(task, dict):
            raise DocGenError("docgen did not show the task")
        return task

    def _decided(self, kind: str, number: int, approved: bool, rule: str) -> None:
        self.course.decisions.append(Decision(kind, number, approved, rule))

    # ---------- the repository, from one decision to the next ----------

    def _begin(self, operation: Mapping[str, Any]) -> None:
        self._running = operation
        self._files = self._contents(operation)
        self._commands = self._commands or operation["kind"] == "COMMAND"

    def _contents(self, operation: Mapping[str, Any] | None) -> dict[str, Any]:
        files = operation["files"] if operation else ()
        root = self._stage.repository
        return {file["path"]: read_inside(root, file["path"]) for file in files}

    def _settle(self) -> bool:
        """Records what changed since the last decision. False if the changes do not stop."""
        limit = time.monotonic() + SETTLING
        while True:
            try:
                now = scan(self._stage.repository, self._bounds.disk)
                break
            except (ManifestError, OSError):
                # Only a process that a command left behind writes while nothing is approved.
                if not self._commands:
                    raise
                if time.monotonic() > limit:
                    return False
                time.sleep(0.1)
        changes = differences(self.tree, now)
        after = self._contents(self._running)
        self.course.intervals.append(Interval(self._running, changes, self._files, after))
        self.tree, self._running, self._files = now, None, {}
        return True

    # ---------- the end ----------

    def _finish(self, task: str) -> None:
        course = self.course
        shown, course.history, course.operations, course.tasks, course.settings = (
            self._stage.end_of_task(task)
        )
        course.task = self._found(shown)


# ---------- whether DocGen and the evaluator agree ----------


def problems(course: Course, settings: Mapping[str, Any]) -> list[str]:
    """What makes the approvals not match, so that the execution is invalid.

    DocGen has to say it approved exactly what the evaluator did. Evaluated code runs as the same
    user as DocGen and can reach its local API, so it could approve in the place of a person.
    ``settings`` is the state of DocGen before the task.
    """
    found = []
    approved = [decision for decision in course.decisions if decision.approved]
    acts: list[str | None] = [None]
    for decision in approved:
        name = "PLAN" if decision.kind == "PLAN" else "OPERATION"
        acts.append(f"approved {name} v{decision.number}")
        if decision.kind == "PLAN":
            acts.append("execution started")
    if course.cancelled:
        acts.append("cancelled by the user")
    said = [change["reason"] for change in course.history if change["actor"] == "USER"]
    if said != acts:
        found.append("approvals: the history of the task has other decisions")

    numbers = {decision.number for decision in approved if decision.kind != "PLAN"}
    taken_back = ("WITHDRAWN",) if course.cancelled else ()
    states = course.states
    if any(state in APPROVED and number not in numbers for number, state in states.items()) or any(
        states.get(number) not in (*APPROVED, *taken_back) for number in numbers
    ):
        found.append("approvals: other operations were approved")
    for operation in course.operations:
        shown = course.shown.get(operation["number"])
        if shown and _content(shown) != _content(operation):
            found.append("approvals: an operation is not the one that was shown")
        if operation["command"] and operation["command"]["preapproved"]:
            found.append("approvals: a command did not ask for approval")
    if course.tasks != 1:
        found.append("approvals: there is another task")
    if any(settings.get(name) != value for name, value in course.settings.items()):
        found.append("approvals: the settings of the project changed")
    return sorted(set(found))


def _content(operation: Mapping[str, Any]) -> Any:
    command = operation["command"] or {}
    return operation["kind"], operation["files"], command.get("name"), command.get("line")
