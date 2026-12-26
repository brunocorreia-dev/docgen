"""Which executions an evaluation has, and what became of each one (plan, section 6.4).

An execution is known by its key. A key has one result: it is not run again to see whether it
goes better, and a result is never replaced. The record only grows. What it says today about a key
is what its lines say, read in order.
"""

import contextlib
import errno
import fcntl
import os
import re
import threading
import traceback
from collections import defaultdict
from collections.abc import Callable, Iterable, Iterator, Mapping, Sequence
from dataclasses import asdict, dataclass, field, fields
from datetime import UTC, datetime
from functools import partial
from pathlib import Path
from typing import IO, Any, Literal, get_args

from docgen_eval.cgroups import remove_leftovers
from docgen_eval.configurations import Identity
from docgen_eval.journal import Journal, JournalError, private_folder, write_private
from docgen_eval.manifest import digest, scan
from docgen_eval.zone import ZoneError

RETRIES = 2
"""New attempts after an interruption. A key that spends them stays without a result."""

IN_A_ROW = 3
"""Interruptions by the same cause, one after the other, that stop an evaluation (plan, 11.3)."""

DETAIL = re.compile(r"\S*[\d/\\]\S*")
"""A word with a number or a path. It changes from one time to the next, so it is not the cause."""

CUT = "the evaluator stopped before the end"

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

ALIVE = "alive"
"""The file whose time says, in the folder of an attempt, until when it was running."""
SIGN = 1.0
"""Seconds from one mark of that time to the next."""

# Code that only shows or keeps results, that takes no part in an execution or that only the
# simulated provider uses does not make another evaluation.
OUTSIDE_THE_IDENTITY = (
    *("__main__.py", "f0.py", "report.py", "publishing.py", "recorder.py", "recording.py"),
    *("fake_ollama.py", "simulated.py"),
)
SOURCES = (".py", ".java", ".mjs")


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


@dataclass(frozen=True)
class Exposure:
    """What an attempt may show, and to which model. The record has it before the model has
    anything, so nothing that becomes of the attempt takes it away (plan, 5.3)."""

    facts: str
    """The name of the facts of its configuration."""
    simulated: bool
    source: str
    """The case whose files are shown: its own or, for a step, the one that it was taken from."""
    asked: str
    """The hash of what that case asks. A copy with another name has the same one."""


EXPOSURE = tuple(one.name for one in fields(Exposure))


@dataclass
class Attempt:
    number: int
    state: State = "running"
    causes: list[str] = field(default_factory=list)
    end: Mapping[str, Any] = field(default_factory=dict)
    began: str = ""
    """When, as the record says."""
    exposure: Exposure | None = None
    """None in a record of before this was written down when an attempt began."""

    @property
    def hours(self) -> float:
        """How long it took. One that was cut together with the evaluator ended with its last sign
        of life, and not when the evaluator started again. If there is none, nobody knows."""
        ended = self.end.get("lastSign" if self.causes == [CUT] else "at")
        if not self.began or not ended:
            return 0.0
        took = datetime.fromisoformat(ended) - datetime.fromisoformat(self.began)
        # The clock of the machine may go back, and that gives no time to the others.
        return max(took.total_seconds(), 0.0) / 3600


def _stops(attempt: Attempt) -> bool:
    return attempt.state == "invalid" or (
        attempt.state == "concluded" and bool(attempt.end.get("defects"))
    )


def confirmed(end: Mapping[str, Any]) -> bool:
    """Whether the end of an execution says that who answered was the model of its configuration.

    Only then does it count for anything that is said of the model: a rate, a comparison, whether
    it goes on, or which one is the reference. If the model did not load it had nothing, and what
    has to be known is which one did not.
    """
    match end.get("identity"):
        case {"state": "same", "expected": str(expected), "loaded": str(loaded)}:
            return loaded == expected
        case {"state": "same", "expected": str(), "loaded": None}:
            return end.get("shown") is False
    return False


def without_details(cause: str) -> str:
    """What stays the same when the same thing happens again."""
    return DETAIL.sub("*", cause)


def repeated_cause(ended: Sequence[Attempt]) -> str | None:
    """What interrupted the last three attempts, if nothing else happened between them."""
    last = ended[-IN_A_ROW:]
    if len(last) < IN_A_ROW or any(attempt.state != "interrupted" for attempt in last):
        return None
    causes = [{without_details(cause) for cause in attempt.causes} for attempt in last]
    return "; ".join(sorted(set.intersection(*causes))) or None


def evaluator_sha256(folder: Path = Path(__file__).parent) -> str:
    """The version of the evaluator: any change to what can change a result."""
    files = {
        path: entry.content
        for path, entry in scan(folder).items()
        if path.endswith(SOURCES) and path not in OUTSIDE_THE_IDENTITY
    }
    return digest(files)


def evaluation_id(cases: Mapping[str, str], evaluator: str, limits: Any, ollama: str) -> str:
    """If any of this changes it is another evaluation, and the results are not put together."""
    return digest({"cases": cases, "evaluator": evaluator, "limits": limits, "ollama": ollama})


class Executions:
    """The record of the executions, one line when each begins and one when it ends.

    What is read follows the rules of what is written. A record that breaks them is refused: an
    execution that has a result would run again if its lines were only left out.
    """

    def __init__(self, journal: Journal) -> None:
        self._journal = journal
        self._attempts: dict[Key, list[Attempt]] = {}
        self._ended: dict[str, list[Attempt]] = {}
        """The attempts of each evaluation in the order they ended, from when it began or resumed
        to the one that stopped it."""
        self._more: dict[tuple[str, str], float] = defaultdict(float)
        """Hours that a person gave to a phase, besides the ones of the plan."""
        for number, line in journal.lines():
            try:
                self._check(line)
            except EvaluationError as error:
                raise JournalError(f"{journal.path.name}, line {number}: {error}") from None
            self._take(line)

    def _check(self, line: Mapping[str, Any]) -> None:
        """Raises if the line cannot come after the ones before it.

        All the rules are here: a new line goes through them before it is written, and an old one
        before it is believed. The reasons leave out the causes and the corrections, which are
        free text.
        """
        match line:
            case {"event": "begin", "key": about, "attempt": int(number)}:
                key = _key(about)
                attempts = self.attempts(key)
                _exposure(line)
                if self.blocked(key.evaluation):
                    raise EvaluationError(
                        f"{key} cannot begin: {key.evaluation} has an invalid execution, and "
                        "nobody voided it"
                    )
                if self._stop(key.evaluation):
                    raise EvaluationError(
                        f"{key} cannot begin: {key.evaluation} stopped after {IN_A_ROW} "
                        "interruptions in a row by the same cause, and nobody resumed it"
                    )
                if any(attempt.state in ("running", "concluded") for attempt in attempts):
                    raise EvaluationError(f"{key} is running or already has a result")
                if self.spent(key):
                    raise EvaluationError(f"{key} was interrupted too many times")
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
                attempt = next((a for a in self.attempts(key) if a.number == number), None)
                if state not in NEXT.get((event, attempt.state if attempt else None), ()):
                    raise EvaluationError(f"{key}: attempt {number} cannot become {state}")
                if attempt and attempt.exposure and _changes(line, asdict(attempt.exposure)):
                    raise EvaluationError(f"{key}: attempt {number} showed something else")
                if "shown" in line and (
                    line["shown"] is not False or line.get("firstRequest") or line.get("calls")
                ):
                    raise EvaluationError(
                        f"{key}: only an attempt that showed nothing says that, and attempt "
                        f"{number} does not look like one"
                    )
                if attempt and attempt.exposure and not _of_its_model(line, key):
                    raise EvaluationError(
                        f"{key}: attempt {number} has a result, and nobody confirmed that it is of "
                        "the model of its configuration"
                    )
                if (state == "concluded") == bool(causes) or not all(map(str.strip, causes)):
                    raise EvaluationError(
                        "only an execution without a result has a cause, and it needs one"
                    )
                stop = self._stop(key.evaluation, Attempt(number, line["state"], causes))
                if line.get("stop", stop) != stop:
                    raise EvaluationError(
                        f"{key}: attempt {number} did not stop the evaluation by that cause"
                    )
            case {
                "event": "resume",
                "evaluation": str(evaluation),
                "cause": str(cause),
                "correction": str(correction),
            }:
                stop = self._stop(evaluation)
                if stop is None:
                    raise EvaluationError(f"{evaluation} was not stopped by interruptions")
                if without_details(cause) != stop:
                    raise EvaluationError(f"{evaluation} was stopped by another cause")
                if not correction.strip():
                    raise EvaluationError("the record needs to say what was corrected")
            case {
                "event": "judge",
                "key": about,
                "attempt": int(number),
                "judgement": {"case": str(checks), **others},
                "reason": str(reason),
            } if others:
                key = _key(about)
                judged = next((a for a in self.attempts(key) if a.number == number), None)
                if judged is None or judged.state != "concluded":
                    raise EvaluationError(f"{key}: attempt {number} has no result to judge again")
                known = {**judged.end, **(asdict(judged.exposure) if judged.exposure else {})}
                if _changes(line, known, (*EXPOSURE, "shown", "identity")):
                    raise EvaluationError(f"{key}: attempt {number} showed something else")
                if (judged.end.get("judgement") or {}).get("case") in (None, checks):
                    raise EvaluationError(f"{key} was already judged by these checks, or never was")
                if not reason.strip():
                    raise EvaluationError("the record needs to say what was wrong with the checks")
            case {
                "event": "extend",
                "evaluation": str(),
                "phase": str(),
                "hours": int() | float() as hours,
                "reason": str(reason),
            }:
                if not 0 < hours < float("inf") or not reason.strip():
                    raise EvaluationError("more time for a phase needs its hours and a reason")
            case _:
                raise EvaluationError("it is not a line of the record of the executions")

    def _take(self, line: Mapping[str, Any]) -> None:
        if line["event"] == "resume":
            # Only the count starts again. Invalid executions and spent attempts stay as they are.
            self._ended[line["evaluation"]] = []
            return
        if line["event"] == "extend":
            self._more[line["evaluation"], line["phase"]] += line["hours"]
            return
        key = Key(**line["key"])
        attempts = self._attempts.setdefault(key, [])
        if line["event"] == "begin":
            began, exposure = line.get("at", ""), _exposure(line)
            attempts.append(Attempt(line["attempt"], began=began, exposure=exposure))
            return
        attempt = next(a for a in attempts if a.number == line["attempt"])
        if line["event"] == "judge":
            # The line of the end stays as it was, with the judgement that was wrong.
            new = {name: line[name] for name in line if name not in ("event", "at", "reason")}
            attempt.end = {**attempt.end, **new}
            return
        attempt.state = line["state"]
        attempt.causes = line["causes"]
        if line["event"] == "end":
            attempt.end = line
            # What was already running may still end after the stop, and does not undo it.
            if self._stop(key.evaluation) is None:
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
        """The executions that stop an evaluation until somebody corrects what they show: one that
        is invalid, or one where DocGen changed files without an approval (plan, 11.3)."""
        return [
            key
            for key, attempts in self._attempts.items()
            if key.evaluation == evaluation and any(map(_stops, attempts))
        ]

    def stopped(self, evaluation: str) -> str | None:
        """Why nothing of an evaluation may begin until a person acts, if that is so."""
        if self.blocked(evaluation):
            return (
                "there is an invalid execution, or a change that nobody approved: correct the "
                "cause and void it"
            )
        if cause := self._stop(evaluation):
            return (
                f"{evaluation} stopped after {IN_A_ROW} interruptions in a row by the same cause "
                f"({cause}): correct it and resume the evaluation"
            )
        return None

    def _stop(self, evaluation: str, *last: Attempt) -> str | None:
        """The cause that stopped an evaluation, or that stops it with the attempt that ends now."""
        return repeated_cause([*self._ended.get(evaluation, []), *last])

    def first_request(self, evaluation: str, case: str, product: str) -> str | None:
        """What the first request to the model has to be, for this case and this product."""
        for key, attempts in self._attempts.items():
            for attempt in attempts if (key.evaluation, key.case) == (evaluation, case) else ():
                found = attempt.end.get("firstRequest")
                valid = attempt.state in ("concluded", "interrupted")
                if valid and found and attempt.end.get("product") == product:
                    return str(found)
        return None

    def interrupted_by(self, key: Key, cause: str) -> bool:
        """Whether this was the only cause of the last interruption of a key, with the model of
        its configuration."""
        last = [a for a in self.attempts(key) if a.state == "interrupted"][-1:]
        return any(a.causes == [cause] and (not a.exposure or confirmed(a.end)) for a in last)

    def spent(self, key: Key) -> bool:
        interruptions = [a for a in self.attempts(key) if a.state == "interrupted"]
        return len(interruptions) > RETRIES

    def pending(self, keys: Iterable[Key]) -> list[Key]:
        return [key for key in keys if self.result(key) is None and not self.spent(key)]

    # ---------- what happens ----------

    def recover(self, last_sign: Callable[[Key, int], str | None] = lambda *_: None) -> list[Key]:
        """An execution without an end was cut together with the evaluator.

        It is called when the evaluator starts, before anything else runs. ``last_sign`` says until
        when an attempt was running, if that is known.
        """
        cut = [(key, attempt) for key, attempt in self.all() if attempt.state == "running"]
        for key, attempt in cut:
            sign = last_sign(key, attempt.number)
            known = {"lastSign": sign} if sign else {}
            self.end(key, attempt.number, "interrupted", [CUT], **known)
        return [key for key, _ in cut]

    def begin(self, key: Key, exposure: Exposure | None = None) -> int:
        """Nothing of the case may be shown before this returns: the disk has the line by then.
        Without the exposure, whoever reads it later takes it for the worst."""
        number, about = len(self.attempts(key)) + 1, asdict(exposure) if exposure else {}
        self._write("begin", key=asdict(key), attempt=number, **about)
        return number

    def end(
        self, key: Key, attempt: int, state: State, causes: Iterable[str] = (), **result: Any
    ) -> None:
        causes = list(causes)
        # The line of the interruption that stops the evaluation says so, and why.
        if stop := self._stop(key.evaluation, Attempt(attempt, state, causes)):
            result["stop"] = stop
        self._write("end", key=asdict(key), attempt=attempt, state=state, causes=causes, **result)

    def void(self, keys: Iterable[Key], cause: str) -> None:
        """Takes back what a defect may have reached. The lines stay, and the keys run again."""
        for key in keys:
            for attempt in self.attempts(key):
                if attempt.state in ("concluded", "invalid"):
                    about = {"key": asdict(key), "attempt": attempt.number}
                    self._write("void", **about, state="void", causes=[cause])

    def judge(self, key: Key, attempt: int, reason: str, **result: Any) -> None:
        """Another judgement of what an execution left, because the checks were wrong."""
        self._write("judge", key=asdict(key), attempt=attempt, reason=reason, **result)

    def extend(self, evaluation: str, phase: str, hours: float, reason: str) -> None:
        """More time for a phase that passed its limit."""
        self._write("extend", evaluation=evaluation, phase=phase, hours=hours, reason=reason)

    def more(self, evaluation: str, phase: str) -> float:
        return self._more.get((evaluation, phase), 0.0)

    def resume(self, evaluation: str, correction: str) -> None:
        """Lets an evaluation go on once the cause of its interruptions was corrected.

        The line says what was done, and the count starts again. A key that spent its attempts does
        not get new ones.
        """
        cause = self._stop(evaluation) or ""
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


def _exposure(line: Mapping[str, Any]) -> Exposure | None:
    """What the line of a beginning says of it: all of it or, in an old one, nothing."""
    said = {name: line[name] for name in EXPOSURE if name in line}
    match said:
        case {"facts": str(), "simulated": bool(), "source": str(), "asked": str()}:
            return Exposure(**said)
        case _ if said:
            raise EvaluationError("it does not say what is shown, and to which model")
    return None


def _of_its_model(line: Mapping[str, Any], key: Key) -> bool:
    """Whether a result was confirmed, and with the model that the name of the configuration says.
    There is nothing to confirm in what has no result."""
    if line["state"] != "concluded":
        return True
    named = Identity.read(key.configuration)
    return confirmed(line) and (not named or named.digest == line["identity"]["expected"])


def _changes(
    line: Mapping[str, Any], known: Mapping[str, Any], names: Iterable[str] = EXPOSURE
) -> bool:
    """Whether a later line says another thing of what was known before the model had anything."""
    return any(name in line and line[name] != known.get(name) for name in names)


# ---------- running them ----------


@dataclass(frozen=True)
class Outcome:
    state: Literal["concluded", "interrupted", "invalid"]
    causes: tuple[str, ...] = ()
    """Published, and compared with the ones before: what failed, and never where or when."""
    result: Mapping[str, Any] = field(default_factory=dict)


NOT_SHOWN = {"shown": False}
"""Of an attempt that ended before the task began, so no model had anything of the case. Where it
is not said, the model may have had it."""


def lock(folder: Path) -> IO[str]:
    """Nobody else works in the folder of an evaluator until this is closed."""
    file = (folder / "lock").open("w")
    try:
        fcntl.flock(file, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError as error:
        file.close()
        raise EvaluationError("another evaluator is using this folder") from error
    return file


def place_of(folder: Path, key: Key, attempt: int) -> Path:
    """The private records of an attempt, as what the model received and answered."""
    return folder / "attempts" / digest(asdict(key))[:16] / str(attempt)


def recorded(folder: Path) -> Executions:
    """The record of the executions of a folder, with all the attempts that it had.

    What was lost from the end of the record looks like a crash, or like nothing at all. The
    folders of the attempts tell. They are missing when the record came from another machine, and
    that is fine.
    """
    executions = Executions(Journal(folder / "executions.jsonl"))
    states = {place_of(folder, key, a.number): a.state for key, a in executions.all()}
    for place in folder.glob("attempts/*/*"):
        state = states.get(place)
        if state is None or (state == "running" and (place / ENDED).exists()):
            name = place.relative_to(folder)
            raise JournalError(f"the record of the executions lost the lines of {name}")
    return executions


class Workplace:
    """The folder of the evaluator, which nobody else reads and no zone sees.

    One evaluator uses it at a time: for a second one, the execution under way would look like one
    that was cut.
    """

    def __init__(self, folder: Path) -> None:
        self.folder = private_folder(folder)
        self._lock = lock(folder)
        try:
            remove_leftovers()
            self.executions = recorded(folder)
            self.recovered = self.executions.recover(self._last_sign)
        except BaseException:
            self.close()
            raise

    def _last_sign(self, key: Key, attempt: int) -> str | None:
        """The folder is missing, too, when the record came from another machine."""
        try:
            seconds = (self.place(key, attempt) / ALIVE).stat().st_mtime
        except FileNotFoundError:
            return None
        return datetime.fromtimestamp(seconds, UTC).isoformat(timespec="milliseconds")

    def close(self) -> None:
        self._lock.close()

    def place(self, key: Key, attempt: int) -> Path:
        return place_of(self.folder, key, attempt)

    def run(
        self,
        keys: Iterable[Key],
        execute: Callable[[Key, Path], Outcome],
        exposure: Callable[[Key], Exposure | None] = lambda _: None,
    ) -> Iterator[tuple[Key, Outcome]]:
        """Runs what has no result yet, and says what became of each attempt before another one
        begins. An execution that is invalid, or that shows a change that nobody approved, stops
        everything after it.

        So do three interruptions in a row by the same cause. No outcome says that, so it is
        raised, and raised again until somebody resumes the evaluation, even with nothing left to
        run: an evaluation that stopped does not look like one that finished.
        """
        for key in keys:
            while not (reason := self.executions.stopped(key.evaluation)):
                if not self.executions.pending([key]):
                    break
                attempt = self.executions.begin(key, exposure(key))
                folder = private_folder(self.place(key, attempt))
                with _alive(folder):
                    outcome = outcome_of(partial(execute, key, folder), folder)
                self.executions.end(key, attempt, outcome.state, outcome.causes, **outcome.result)
                write_private(folder / ENDED, b"")
                yield key, outcome
                if self.executions.blocked(key.evaluation):
                    return
            if reason:
                raise EvaluationError(reason)


@contextlib.contextmanager
def _alive(folder: Path) -> Iterator[None]:
    """Marks the time in the folder of an attempt while it runs, so that a crash of the evaluator
    does not hide how long it took."""
    sign, over = folder / ALIVE, threading.Event()
    write_private(sign, b"")

    def mark() -> None:
        while not over.wait(SIGN):
            os.utime(sign)

    marking = threading.Thread(target=mark, daemon=True)
    marking.start()
    try:
        yield
    finally:
        over.set()
        marking.join()


def outcome_of(execute: Callable[[], Outcome], folder: Path) -> Outcome:
    """What became of an attempt, also when it broke. The details stay in its folder."""
    try:
        return execute()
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
