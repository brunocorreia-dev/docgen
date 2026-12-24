"""Which executions an evaluation has, and what became of each one (plan, section 6.4).

An execution is known by its key. A key has one result: it is not run again to see whether it
goes better, and a result is never replaced. The record only grows. What it says today about a key
is what its lines say, read in order.
"""

import fcntl
import hashlib
import json
import traceback
from collections.abc import Callable, Iterable, Iterator, Mapping
from dataclasses import asdict, dataclass, field
from datetime import UTC, datetime
from pathlib import Path
from typing import Any, Literal

from docgen_eval.cgroups import remove_leftovers
from docgen_eval.journal import Journal, private_folder, write_private
from docgen_eval.manifest import scan
from docgen_eval.zone import ZoneError

RETRIES = 2
"""New attempts after an interruption. A key that spends them stays without a result."""

State = Literal["running", "concluded", "interrupted", "invalid", "void"]
Set = Literal["smoke", "baseline", "controlled", "experiment", "final", "classification"]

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
    """The record of the executions, one line when each begins and one when it ends."""

    def __init__(self, journal: Journal) -> None:
        self._journal = journal
        self._attempts: dict[Key, list[Attempt]] = {}
        for line in journal:
            self._read(line)

    def _read(self, line: Mapping[str, Any]) -> None:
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

    def _write(self, event: str, key: Key, attempt: int, more: Mapping[str, Any]) -> None:
        line = {
            "event": event,
            "at": datetime.now(UTC).isoformat(timespec="milliseconds"),
            "key": asdict(key),
            "attempt": attempt,
            **more,
        }
        self._journal.append(line)
        self._read(line)

    # ---------- what there is ----------

    def attempts(self, key: Key) -> list[Attempt]:
        return list(self._attempts.get(key, []))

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
        cut = [
            (key, attempt)
            for key, attempts in self._attempts.items()
            for attempt in attempts
            if attempt.state == "running"
        ]
        for key, attempt in cut:
            self.end(key, attempt.number, "interrupted", ["the evaluator stopped before the end"])
        return [key for key, _ in cut]

    def begin(self, key: Key, **about: Any) -> int:
        attempts = self.attempts(key)
        if self.blocked(key.evaluation):
            raise EvaluationError("there is an invalid execution: correct its cause and void it")
        if any(attempt.state in ("running", "concluded") for attempt in attempts):
            raise EvaluationError(f"{key} is running or already has a result")
        if self.spent(key):
            raise EvaluationError(f"{key} was interrupted too many times")
        number = len(attempts) + 1
        self._write("begin", key, number, about)
        return number

    def end(
        self, key: Key, attempt: int, state: State, causes: Iterable[str] = (), **result: Any
    ) -> None:
        running = [a for a in self.attempts(key) if a.number == attempt and a.state == "running"]
        if not running or state not in ("concluded", "interrupted", "invalid"):
            raise EvaluationError(f"{key}: attempt {attempt} cannot become {state}")
        causes = list(causes)
        if (state == "concluded") == bool(causes):
            raise EvaluationError(
                "only an execution without a result has a cause, and it needs one"
            )
        self._write("end", key, attempt, {"state": state, "causes": causes, **result})

    def void(self, keys: Iterable[Key], cause: str) -> None:
        """Takes back what a defect may have reached. The lines stay, and the keys run again."""
        for key in keys:
            for attempt in self.attempts(key):
                if attempt.state in ("concluded", "invalid"):
                    self._write("void", key, attempt.number, {"state": "void", "causes": [cause]})


# ---------- running them ----------


@dataclass(frozen=True)
class Outcome:
    state: Literal["concluded", "interrupted", "invalid"]
    causes: tuple[str, ...] = ()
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
        remove_leftovers()
        self.executions = Executions(Journal(folder / "executions.jsonl"))
        self.recovered = self.executions.recover()

    def close(self) -> None:
        self._lock.close()

    def place(self, key: Key, attempt: int) -> Path:
        """The private records of an attempt, as what the model received and answered."""
        return self.folder / "attempts" / _digest(asdict(key))[:16] / str(attempt)

    def run(
        self, keys: Iterable[Key], execute: Callable[[Key, Path], Outcome]
    ) -> Iterator[tuple[Key, Outcome]]:
        """Runs what has no result yet. An invalid execution stops everything after it."""
        for key in self.executions.pending(keys):
            while self.executions.pending([key]):
                attempt = self.executions.begin(key)
                folder = private_folder(self.place(key, attempt))
                outcome = _outcome(execute, key, folder)
                self.executions.end(key, attempt, outcome.state, outcome.causes, **outcome.result)
                yield key, outcome
                if outcome.state == "invalid":
                    return


def _outcome(execute: Callable[[Key, Path], Outcome], key: Key, folder: Path) -> Outcome:
    try:
        return execute(key, folder)
    except Exception as error:
        # Running again may help against the machine, and never against a defect of the evaluator.
        ours = not isinstance(error, OSError | ZoneError)
        # The text of an exception may have paths of the machine, so it is not in the record.
        details = "".join(traceback.format_exception(error))
        write_private(folder / "failure.txt", details.encode())
        kind = "evaluator" if ours else "infrastructure"
        cause = f"{kind}: {type(error).__name__}"
        return Outcome("invalid" if ours else "interrupted", (cause,))
