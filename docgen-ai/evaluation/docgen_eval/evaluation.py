"""Which executions an evaluation has, and what became of each one (plan, section 6.4).

An execution is known by its key. A key has one result: it is not run again to see whether it
goes better, and a result is never replaced. The record only grows. What it says today about a key
is what its lines say, read in order.
"""

import errno
import fcntl
import hashlib
import json
import re
import traceback
from collections.abc import Callable, Iterable, Iterator, Mapping, Sequence
from dataclasses import asdict, dataclass, field
from datetime import UTC, datetime
from pathlib import Path
from typing import Any, Literal, get_args

from docgen_eval.cgroups import remove_leftovers
from docgen_eval.journal import Journal, JournalError, private_folder, write_private
from docgen_eval.manifest import scan
from docgen_eval.zone import ZoneError

RETRIES = 2
"""New attempts after an interruption. A key that spends them stays without a result."""

IN_A_ROW = 3
"""Interruptions by the same cause, one after the other, that stop an evaluation (plan, 11.3)."""

DETAIL = re.compile(r"\S*[\d/\\]\S*")
"""A word with a number or a path. It changes from one time to the next, so it is not the cause."""

State = Literal["running", "concluded", "interrupted", "invalid", "void"]
NEXT: Mapping[tuple[str, State | None], tuple[State, ...]] = {
    ("end", "running"): ("concluded", "interrupted", "invalid"),
    ("void", "concluded"): ("void",),
    ("void", "invalid"): ("void",),
}
"""What an attempt may become, by the event and by what it was. Nothing else happens to it."""

Set = Literal["smoke", "baseline", "controlled", "experiment", "final", "classification"]

ENDED = "ended"
"""The file that says, in the folder of an attempt, that its end is in the record."""

# Code that only shows results, or that only the tests use, does not make another evaluation.
OUTSIDE_THE_IDENTITY = ("report.py", "fake_ollama.py")


class EvaluationError(Exception):
    """What was asked would break the record."""


@dataclass(frozen=True)
class Key:
    evaluation: str
    set: Set
    configuration: str
    case: str
    repetition: int

    def __str__(self) -> str:
        return f"{self.set}/{self.configuration}/{self.case}/{self.repetition}"


@dataclass
class Attempt:
    number: int
    state: State = "running"
    causes: list[str] = field(default_factory=list)
    end: Mapping[str, Any] = field(default_factory=dict)


def repeated_cause(ended: Sequence[Attempt]) -> str | None:
    """What interrupted the last three attempts, if nothing else happened between them."""
    last = ended[-IN_A_ROW:]
    if len(last) < IN_A_ROW or any(attempt.state != "interrupted" for attempt in last):
        return None
    causes = [{DETAIL.sub("*", cause) for cause in attempt.causes} for attempt in last]
    return "; ".join(sorted(set.intersection(*causes))) or None


def evaluator_sha256(folder: Path = Path(__file__).parent) -> str:
    """The version of the evaluator: any change to what can change a result."""
    files = {
        path: entry.content
        for path, entry in scan(folder).items()
        if path.endswith(".py") and path not in OUTSIDE_THE_IDENTITY
    }
    return _digest(files)


def evaluation_id(cases: Mapping[str, str], evaluator: str, limits: Any, ollama: str) -> str:
    """If any of this changes it is another evaluation, and the results are not put together."""
    parts = {"cases": cases, "evaluator": evaluator, "limits": limits, "ollama": ollama}
    return _digest(parts)[:12]


def _digest(value: Any) -> str:
    return hashlib.sha256(json.dumps(value, sort_keys=True).encode()).hexdigest()


class Executions:
    """The record of the executions, one line when each begins and one when it ends.

    What is read follows the rules of what is written. A record that breaks them is refused: an
    execution that has a result would run again if its lines were only left out.
    """

    def __init__(self, journal: Journal) -> None:
        self._journal = journal
        self._attempts: dict[Key, list[Attempt]] = {}
        self._ended: dict[str, list[Attempt]] = {}
        """The attempts of each evaluation in the order they ended, since it began or resumed."""
        for number, line in journal.lines():
            try:
                self._check(line)
            except EvaluationError as error:
                raise JournalError(f"{journal.path.name}, line {number}: {error}") from None
            self._take(line)

    def _check(self, line: Mapping[str, Any]) -> None:
        """Raises if the line cannot come after the ones before it."""
        match line:
            case {"event": "begin", "key": about, "attempt": int(number)}:
                key = _key(about)
                attempts = self.attempts(key)
                if self.blocked(key.evaluation):
                    raise EvaluationError(f"{key} cannot begin after an invalid execution")
                if any(attempt.state in ("running", "concluded") for attempt in attempts):
                    raise EvaluationError(f"{key} is running or already has a result")
                if number != len(attempts) + 1:
                    raise EvaluationError(f"{key}: attempt {number} is not the next one")
            case {
                "event": "end" | "void" as event,
                "key": about,
                "attempt": int(number),
                "state": str(state),
                "causes": [*causes],
            } if all(isinstance(cause, str) for cause in causes):
                key = _key(about)
                earlier = next((a.state for a in self.attempts(key) if a.number == number), None)
                if state not in NEXT.get((event, earlier), ()):
                    raise EvaluationError(f"{key}: attempt {number} cannot become {state}")
                if (state == "concluded") == bool(causes):
                    raise EvaluationError(
                        "only an execution without a result has a cause, and it needs one"
                    )
            case {"event": "resume", "evaluation": str(), "cause": str(), "correction": str()}:
                pass
            case _:
                raise EvaluationError("it is not a line of the record of the executions")

    def _take(self, line: Mapping[str, Any]) -> None:
        if line["event"] == "resume":
            self._ended[line["evaluation"]] = []
            return
        key = Key(**line["key"])
        attempts = self._attempts.setdefault(key, [])
        if line["event"] == "begin":
            attempts.append(Attempt(line["attempt"]))
            return
        attempt = next(a for a in attempts if a.number == line["attempt"])
        attempt.state = line["state"]
        attempt.causes = line["causes"]
        if line["event"] == "end":
            attempt.end = line
            self._ended.setdefault(key.evaluation, []).append(attempt)

    def _write(self, event: str, **fields: Any) -> None:
        at = datetime.now(UTC).isoformat(timespec="milliseconds")
        line = {"event": event, "at": at, **fields}
        self._check(line)
        self._journal.append(line)
        self._take(line)

    # ---------- what there is ----------

    def attempts(self, key: Key) -> list[Attempt]:
        return list(self._attempts.get(key, []))

    def all(self) -> Iterator[tuple[Key, Attempt]]:
        return ((key, attempt) for key, found in self._attempts.items() for attempt in found)

    def result(self, key: Key) -> Mapping[str, Any] | None:
        """The one result of a key, if it has one."""
        return next((a.end for a in self.attempts(key) if a.state == "concluded"), None)

    def concluded(self) -> dict[Key, Mapping[str, Any]]:
        results = {key: self.result(key) for key in self._attempts}
        return {key: result for key, result in results.items() if result is not None}

    def blocked(self, evaluation: str) -> list[Key]:
        """Invalid executions whose cause nobody said to have corrected yet."""
        return [
            key
            for key, attempts in self._attempts.items()
            if key.evaluation == evaluation and any(a.state == "invalid" for a in attempts)
        ]

    def stopped(self, evaluation: str) -> str | None:
        """Why nothing of an evaluation may begin until a person acts, if that is so."""
        if self.blocked(evaluation):
            return "there is an invalid execution: correct its cause and void it"
        if cause := repeated_cause(self._ended.get(evaluation, [])):
            return (
                f"{evaluation} stopped after {IN_A_ROW} interruptions in a row by the same cause "
                f"({cause}): correct it and resume the evaluation"
            )
        return None

    def first_request(self, evaluation: str, case: str, product: str) -> str | None:
        """What the first request to the model has to be, for this case and this product."""
        for key, attempts in self._attempts.items():
            for attempt in attempts if (key.evaluation, key.case) == (evaluation, case) else ():
                found = attempt.end.get("firstRequest")
                valid = attempt.state in ("concluded", "interrupted")
                if valid and found and attempt.end.get("product") == product:
                    return str(found)
        return None

    def spent(self, key: Key) -> bool:
        interruptions = [a for a in self.attempts(key) if a.state == "interrupted"]
        return len(interruptions) > RETRIES

    def pending(self, keys: Iterable[Key]) -> list[Key]:
        return [key for key in keys if self.result(key) is None and not self.spent(key)]

    # ---------- what happens ----------

    def recover(self) -> list[Key]:
        """An execution without an end was cut together with the evaluator.

        It is called when the evaluator starts, before anything else runs.
        """
        cut = [(key, attempt) for key, attempt in self.all() if attempt.state == "running"]
        for key, attempt in cut:
            self.end(key, attempt.number, "interrupted", ["the evaluator stopped before the end"])
        return [key for key, _ in cut]

    def begin(self, key: Key, **about: Any) -> int:
        if reason := self.stopped(key.evaluation):
            raise EvaluationError(reason)
        if self.spent(key):
            raise EvaluationError(f"{key} was interrupted too many times")
        number = len(self.attempts(key)) + 1
        self._write("begin", key=asdict(key), attempt=number, **about)
        return number

    def end(
        self, key: Key, attempt: int, state: State, causes: Iterable[str] = (), **result: Any
    ) -> None:
        causes = list(causes)
        # The line of the interruption that stops the evaluation says so, and why.
        ended = [*self._ended.get(key.evaluation, []), Attempt(attempt, state, causes)]
        if stop := repeated_cause(ended):
            result["stop"] = stop
        self._write("end", key=asdict(key), attempt=attempt, state=state, causes=causes, **result)

    def void(self, keys: Iterable[Key], cause: str) -> None:
        """Takes back what a defect may have reached. The lines stay, and the keys run again."""
        for key in keys:
            for attempt in self.attempts(key):
                if attempt.state in ("concluded", "invalid"):
                    about = {"key": asdict(key), "attempt": attempt.number}
                    self._write("void", **about, state="void", causes=[cause])

    def resume(self, evaluation: str, correction: str) -> None:
        """Lets an evaluation go on once the cause of its interruptions was corrected.

        The line says what was done, and the count starts again. A key that spent its attempts does
        not get new ones.
        """
        cause = repeated_cause(self._ended.get(evaluation, []))
        if cause is None:
            raise EvaluationError(f"{evaluation} was not stopped by interruptions")
        if not correction.strip():
            raise EvaluationError("the record needs to say what was corrected")
        self._write("resume", evaluation=evaluation, cause=cause, correction=correction)


def _key(about: Any) -> Key:
    match about:
        case {
            "evaluation": str(),
            "set": str(name),
            "configuration": str(),
            "case": str(),
            "repetition": int(),
            **others,
        } if name in get_args(Set) and not others:
            return Key(**about)
    raise EvaluationError("it does not say which execution it is about")


# ---------- running them ----------


@dataclass(frozen=True)
class Outcome:
    state: Literal["concluded", "interrupted", "invalid"]
    causes: tuple[str, ...] = ()
    """Published, and compared with the ones before: what failed, and never where or when."""
    result: Mapping[str, Any] = field(default_factory=dict)


class Workplace:
    """The folder of the evaluator, which nobody else reads and no zone sees.

    One evaluator uses it at a time: for a second one, the execution under way would look like one
    that was cut.
    """

    def __init__(self, folder: Path) -> None:
        self.folder = private_folder(folder)
        self._lock = (folder / "lock").open("w")
        try:
            fcntl.flock(self._lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as error:
            self._lock.close()
            raise EvaluationError("another evaluator is using this folder") from error
        try:
            remove_leftovers()
            self.executions = Executions(Journal(folder / "executions.jsonl"))
            self._check_folders()
            self.recovered = self.executions.recover()
        except BaseException:
            self.close()
            raise

    def _check_folders(self) -> None:
        """What was lost from the end of the record looks like a crash, or like nothing at all.

        The folders of the attempts tell. They are missing when the record came from another
        machine, and that is fine.
        """
        states = {
            self.place(key, attempt.number): attempt.state for key, attempt in self.executions.all()
        }
        for folder in self.folder.glob("attempts/*/*"):
            state = states.get(folder)
            if state is None or (state == "running" and (folder / ENDED).exists()):
                name = folder.relative_to(self.folder)
                raise JournalError(f"the record of the executions lost the lines of {name}")

    def close(self) -> None:
        self._lock.close()

    def place(self, key: Key, attempt: int) -> Path:
        """The private records of an attempt, as what the model received and answered."""
        return self.folder / "attempts" / _digest(asdict(key))[:16] / str(attempt)

    def run(
        self, keys: Iterable[Key], execute: Callable[[Key, Path], Outcome]
    ) -> Iterator[tuple[Key, Outcome]]:
        """Runs what has no result yet. An invalid execution stops everything after it.

        So do three interruptions in a row by the same cause. No outcome says that, so it is
        raised, and raised again until somebody resumes the evaluation, even with nothing left to
        run: an evaluation that stopped does not look like one that finished.
        """
        for key in keys:
            while not (reason := self.executions.stopped(key.evaluation)):
                if not self.executions.pending([key]):
                    break
                attempt = self.executions.begin(key)
                folder = private_folder(self.place(key, attempt))
                outcome = _outcome(execute, key, folder)
                self.executions.end(key, attempt, outcome.state, outcome.causes, **outcome.result)
                write_private(folder / ENDED, b"")
                yield key, outcome
                if outcome.state == "invalid":
                    return
            if reason:
                raise EvaluationError(reason)


def _outcome(execute: Callable[[Key, Path], Outcome], key: Key, folder: Path) -> Outcome:
    try:
        return execute(key, folder)
    except Exception as error:
        # Running again may help against the machine, and never against a defect of the evaluator.
        ours = not isinstance(error, OSError | ZoneError)
        # The text of an exception may have paths of the machine, so it is not in the record.
        details = "".join(traceback.format_exception(error))
        write_private(folder / "failure.txt", details.encode())
        cause = f"{'evaluator' if ours else 'infrastructure'}: {_name(error)}"
        return Outcome("invalid" if ours else "interrupted", (cause,))


def _name(error: Exception) -> str:
    # The type alone would make a full disk and too many open files the same cause.
    code = errno.errorcode.get(error.errno or 0) if type(error) is OSError else None
    return f"{type(error).__name__} {code}" if code else type(error).__name__
