"""The time of a phase is seen before every attempt, and not only between executions (plan, 11.3).

The clock of the record only moves when an execution says so, so no test waits for anything.
"""

import dataclasses
import os
import time
from collections.abc import Callable, Iterator
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import pytest
from conftest import CONFIRMED
from docgen_eval import evaluation, phases
from docgen_eval.case import load_all
from docgen_eval.evaluation import EvaluationError, Key, Outcome, Workplace
from docgen_eval.frozen import Frozen, draw
from docgen_eval.phases import Candidates, PhaseError, Phases
from test_configurations import CASES, Record, about, whole
from test_report import task

STEPS = {"planner-one": "", "memory-one": ""}
FROZEN = Frozen("a seed", draw(load_all().values(), "a seed"), STEPS)
CANDIDATES = Candidates(small=("a", "b", "c"), medium=("big", "bigger"))

LIMITS = {
    "F1": timedelta(hours=6, minutes=36),
    "F2": timedelta(hours=7, minutes=21),
    "F3": timedelta(hours=3, minutes=36),
    "F4": timedelta(hours=2, minutes=24),
}
"""As the plan has them. None of the products that make them is exact in floating point."""

DONE = Outcome(
    "concluded",
    (),
    {"success": True, "failure": None, "ended": "finished", "seconds": {"total": 60}}
    | {"answers": {"agents": {"planner": {"steps": 1, "valid": 1, "first": 1}}}, **CONFIRMED},
)
QUARTER = timedelta(minutes=15)
NOW = timedelta()


def broken(cause: str = "provider: cut") -> Outcome:
    return Outcome("interrupted", (cause,))


class Clock(datetime):
    at: datetime

    @classmethod
    def now(cls, tz: Any = None) -> datetime:
        return cls.at.astimezone(tz)


@pytest.fixture(autouse=True)
def clock(monkeypatch: pytest.MonkeyPatch) -> type[Clock]:
    Clock.at = datetime(2026, 12, 25, tzinfo=UTC)
    monkeypatch.setattr(evaluation, "datetime", Clock)
    return Clock


class Computer:
    """How long each attempt takes, and how it ends. The last one goes on happening."""

    def __init__(self, *attempts: tuple[timedelta, Outcome]) -> None:
        self._attempts = list(attempts)
        self.began: list[Key] = []

    def __call__(self, key: Key, folder: Path) -> Outcome:
        self.began.append(key)
        more = len(self._attempts) > 1
        took, outcome = self._attempts.pop(0) if more else self._attempts[0]
        Clock.at += took
        return outcome


class Evaluator:
    """One folder, and the phases of one evaluation in it."""

    def __init__(self, folder: Path, evaluation: str = "e1", version: str = "observed") -> None:
        self.place = Workplace(folder)
        self.executions = self.place.executions
        self.plan = Phases(
            evaluation,
            self.executions,
            FROZEN,
            tuple(STEPS),
            CANDIDATES,
            lambda model, controlled: f"{model}, {'controlled' if controlled else version}",
        )

    def again(self, **others: str) -> "Evaluator":
        """The same folder, after the evaluator started again."""
        self.place.close()
        return Evaluator(self.place.folder, **others)

    def run(self, phase: phases.Phase, computer: Computer) -> tuple[list[str], str]:
        """What became of each attempt, and why it stopped if it did."""
        states = []
        try:
            for _, outcome in self.plan.run(phase, lambda keys: self.place.run(keys, computer)):
                states.append(outcome.state)
        except (PhaseError, EvaluationError) as error:
            return states, str(error)
        return states, ""

    def before(self, phase: phases.Phase) -> None:
        """All that comes before a phase, in no time."""
        for one in phases.PHASES[: phases.PHASES.index(phase)]:
            assert self.run(one, Computer((NOW, DONE)))[1] == ""

    def record(self) -> bytes:
        return (self.place.folder / "executions.jsonl").read_bytes()


@pytest.fixture
def evaluator(tmp_path: Path) -> Iterator[Evaluator]:
    evaluator = Evaluator(tmp_path / "eval")
    yield evaluator
    evaluator.place.close()


def hours(of: float) -> Any:
    return pytest.approx(of, abs=1e-6)


# ---------- before every attempt ----------


@pytest.mark.parametrize("cause", [lambda _: "provider: cut", lambda n: f"provider: {'x' * n}"])
def test_no_attempt_begins_after_the_time_of_the_phase(
    evaluator: Evaluator, cause: Callable[[int], str]
) -> None:
    """The case of the review: 6.50 hours, a limit of 6.60 and attempts of 0.25. The same
    execution went on to 7.00 and to 7.25."""
    computer = Computer(
        (timedelta(hours=6.5), DONE), *((QUARTER, broken(cause(n))) for n in (1, 2, 3, 4))
    )
    states, reason = evaluator.run("F1", computer)
    assert states == ["concluded", "interrupted"]
    assert evaluator.plan.hours("F1") == hours(6.75)
    assert computer.began == evaluator.plan.keys("F1")[:2]
    # What to do is there, and it is not said to be another cause.
    assert "F1 took more than" in reason
    assert "6.75" in reason
    assert "6.60" in reason
    assert "extend F1 --hours" in reason
    assert evaluator.executions.stopped("e1") is None


@pytest.mark.parametrize(("late", "goes_on"), [(-1, True), (0, False), (1, False)])
@pytest.mark.parametrize("phase", phases.PHASES)
@pytest.mark.parametrize("last", [DONE, broken()])
def test_the_time_of_each_phase_is_the_one_of_the_plan(
    evaluator: Evaluator, phase: phases.Phase, last: Outcome, late: int, goes_on: bool
) -> None:
    """To the millisecond, which is what the record has."""
    evaluator.before(phase)
    second = QUARTER + timedelta(milliseconds=late)
    computer = Computer((LIMITS[phase] - QUARTER, DONE), (second, last), (NOW, DONE))
    states, reason = evaluator.run(phase, computer)
    left = len(evaluator.plan.pending(phase))
    if goes_on:
        assert (left, reason) == (0, "")
        assert len(states) > len(evaluator.plan.keys(phase)) - 1
    else:
        assert states == ["concluded", last.state]
        assert left == len(evaluator.plan.keys(phase)) - (2 if last is DONE else 1)
        assert f"{phase} took {'more than' if late else 'all of'} the time it has" in reason
        assert f"extend {phase} --hours" in reason


def test_a_phase_that_is_already_over_its_time_begins_nothing(evaluator: Evaluator) -> None:
    key = evaluator.plan.keys("F1")[3]
    for minutes in (200, 201):
        number = evaluator.executions.begin(key)
        Clock.at += timedelta(minutes=minutes)
        evaluator.executions.end(key, number, "interrupted", ["provider: cut"])
    computer = Computer((NOW, DONE))
    states, reason = evaluator.run("F1", computer)
    assert states == computer.began == []
    assert "F1 took more than" in reason


def test_a_restart_gives_no_more_time(evaluator: Evaluator) -> None:
    evaluator.run("F1", Computer((timedelta(hours=6.5), DONE), (QUARTER, broken())))
    record = evaluator.record()
    for _ in range(2):
        evaluator = evaluator.again()
        Clock.at += timedelta(days=1)
        states, reason = evaluator.run("F1", computer := Computer((NOW, DONE)))
        assert states == computer.began == []
        assert "F1 took more than" in reason
        assert evaluator.plan.hours("F1") == hours(6.75)
    assert evaluator.record() == record


# ---------- what was already done ----------


def test_a_result_that_passes_the_limit_is_kept(evaluator: Evaluator) -> None:
    computer = Computer((timedelta(hours=6.5), DONE), (QUARTER, DONE))
    states, reason = evaluator.run("F1", computer)
    assert (states, computer.began) == (["concluded"] * 2, evaluator.plan.keys("F1")[:2])
    assert "F1 took more than" in reason
    evaluator = evaluator.again()
    assert list(evaluator.executions.concluded()) == computer.began
    assert evaluator.plan.pending("F1") == evaluator.plan.keys("F1")[2:]


@pytest.mark.parametrize("last", [DONE, broken()])
def test_the_last_execution_of_a_phase_does_not_hide_that_it_took_too_long(
    evaluator: Evaluator, last: Outcome
) -> None:
    """Nothing was left to be refused, so the phase looked like one that ended in time, and the
    next one began."""
    first = [(timedelta(hours=0.7), DONE)] * 9
    if last is not DONE:
        # The attempts that it had before are spent, so nothing is left with it either.
        key = evaluator.plan.keys("F1")[-1]
        for cause in ("provider: one", "provider: two"):
            number = evaluator.executions.begin(key)
            evaluator.executions.end(key, number, "interrupted", [cause])
    states, reason = evaluator.run("F1", Computer(*first, (timedelta(hours=0.45), last)))
    assert states == ["concluded"] * 9 + [last.state]
    assert evaluator.plan.pending("F1") == []
    assert "F1 took more than" in reason

    # It is said again until a person answers, and before anything of the next phase.
    computer = Computer((NOW, DONE))
    evaluator = evaluator.again()
    for phase in ("F1", "F2"):
        states, reason = evaluator.run(phase, computer)
        assert states == computer.began == []
        assert "F1 took more than" in reason

    evaluator.executions.extend("e1", "F1", 0.1, "the machine was busy")
    assert "F1 took more than" in evaluator.run("F2", computer)[1]
    evaluator.executions.extend("e1", "F1", 0.05, "all that it took")
    assert evaluator.run("F1", computer) == ([], "")
    assert evaluator.run("F2", computer) == (["concluded"] * 18, "")


def test_a_phase_that_ends_exactly_at_its_limit_ended_in_time(evaluator: Evaluator) -> None:
    assert evaluator.run("F1", Computer((LIMITS["F1"] / 10, DONE))) == (["concluded"] * 10, "")
    assert evaluator.plan.hours("F1") == hours(6.6)
    assert evaluator.run("F2", Computer((NOW, DONE))) == (["concluded"] * 18, "")


# ---------- the time counts, whatever it was of ----------


def test_what_was_voided_or_lost_took_its_time(evaluator: Evaluator) -> None:
    computer = Computer((QUARTER, broken()), (QUARTER, DONE), (NOW, DONE))
    evaluator.run("F1", computer)
    assert evaluator.plan.hours("F1") == hours(0.5)
    evaluator.executions.void([evaluator.plan.keys("F1")[0]], "the checks were wrong")
    evaluator.run("F1", Computer((QUARTER, DONE)))
    for _ in range(2):
        assert evaluator.plan.hours("F1") == hours(0.75)
        assert [evaluator.plan.hours(other) for other in ("F2", "F3", "F4")] == [0, 0, 0]
        evaluator = evaluator.again()


def test_an_attempt_that_was_cut_took_its_time_until_the_last_sign_of_it(
    evaluator: Evaluator,
) -> None:
    """The line of its end is of the next start, which may be of another day."""
    key = evaluator.plan.keys("F1")[0]
    began = Clock.at

    def dies(key: Key, folder: Path) -> Outcome:
        raise KeyboardInterrupt

    with pytest.raises(KeyboardInterrupt):
        next(evaluator.place.run([key], dies))
    sign = (began + timedelta(hours=6.7)).timestamp()
    os.utime(evaluator.place.place(key, 1) / evaluation.ALIVE, (sign, sign))

    Clock.at += timedelta(days=2)
    evaluator = evaluator.again()
    assert evaluator.place.recovered == [key]
    for _ in range(2):
        assert evaluator.plan.hours("F1") == hours(6.7)
        assert "F1 took more than" in evaluator.run("F1", Computer((NOW, DONE)))[1]
        evaluator = evaluator.again()


def test_what_is_not_known_of_an_attempt_that_was_cut_is_not_made_up(
    evaluator: Evaluator,
) -> None:
    """As when the record came from another machine, without the folders."""
    evaluator.executions.begin(evaluator.plan.keys("F1")[0])
    Clock.at += timedelta(days=2)
    evaluator = evaluator.again()
    assert len(evaluator.place.recovered) == 1
    assert evaluator.plan.hours("F1") == 0
    assert b"lastSign" not in evaluator.record()


def test_a_clock_that_goes_back_gives_no_time_back(evaluator: Evaluator) -> None:
    evaluator.run("F1", Computer((timedelta(hours=6), DONE), (-timedelta(hours=3), DONE)))
    assert evaluator.plan.hours("F1") == hours(6)


def test_another_version_of_a_model_does_not_start_the_time_again(evaluator: Evaluator) -> None:
    """Its executions are others, and the phase of the evaluation is the same."""
    evaluator.run("F1", Computer((timedelta(hours=6.5), DONE), (QUARTER, broken())))
    evaluator = evaluator.again(version="observed, and another digest")
    assert len(evaluator.plan.pending("F1")) == 10
    assert evaluator.plan.hours("F1") == hours(6.75)
    states, reason = evaluator.run("F1", computer := Computer((NOW, DONE)))
    assert states == computer.began == []
    assert "F1 took more than" in reason


def test_another_reference_does_not_start_the_time_again(evaluator: Evaluator) -> None:
    evaluator.before("F3")
    evaluator.run("F3", Computer((timedelta(hours=4), DONE)))
    first = evaluator.plan.reference()
    # The first cases of the reference were wrong after all, so it is another model now.
    of_first = [k for k in evaluator.executions.concluded() if k.configuration.startswith(first)]
    voided = [key for key in of_first if key.repetition == 1]
    evaluator.executions.void(voided, "the checks were wrong")
    wrong = dataclasses.replace(DONE, result={**DONE.result, "success": False})
    for phase in ("F1", "F2"):
        evaluator.run(phase, Computer((NOW, wrong)))
    assert evaluator.plan.reference() != first
    assert evaluator.plan.hours("F3") == hours(4)
    assert "F3 took more than" in evaluator.run("F3", Computer((NOW, DONE)))[1]


# ---------- more time, and the other reasons to stop ----------


def test_a_person_gives_more_time_and_no_more_than_that(evaluator: Evaluator) -> None:
    computer = Computer((timedelta(hours=6.5), DONE), (QUARTER, DONE))
    evaluator.run("F1", computer)
    evaluator.executions.extend("e1", "F1", 0.3, "the machine was busy")
    evaluator = evaluator.again()
    states, reason = evaluator.run("F1", computer)
    # 6.75 of 6.90, and then 7.00.
    assert states == ["concluded"]
    assert "7.00" in reason
    assert "6.90" in reason
    # Nobody gave time to the other phases, nor to another evaluation.
    assert [evaluator.plan.limit(other) for other in ("F2", "F3", "F4")] == [
        pytest.approx(LIMITS[other] / timedelta(hours=1)) for other in ("F2", "F3", "F4")
    ]
    other = evaluator.again(evaluation="e2")
    assert other.plan.limit("F1") == pytest.approx(6.6)
    assert other.plan.hours("F1") == 0


@pytest.mark.parametrize("spent", [0, 6])
def test_three_interruptions_by_a_cause_still_stop_the_evaluation(
    evaluator: Evaluator, spent: int
) -> None:
    computer = Computer((timedelta(hours=spent), DONE), (QUARTER, broken()))
    states, reason = evaluator.run("F1", computer)
    assert states == ["concluded", *["interrupted"] * 3]
    assert "3 interruptions in a row by the same cause (provider: cut)" in reason

    # At 6.75 hours both are true. Each one waits for its own answer, and nothing begins before.
    evaluator = evaluator.again()
    assert evaluator.run("F1", computer) == ([], reason)
    evaluator.executions.resume("e1", "Ollama was updated")
    good = Computer((NOW, DONE))
    if spent:
        states, reason = evaluator.run("F1", good)
        assert states == good.began == []
        assert "F1 took more than" in reason
        evaluator.executions.extend("e1", "F1", 1, "the interruptions took it")
    assert evaluator.run("F1", good) == (["concluded"] * 8, "")


def test_the_last_execution_does_not_hide_that_the_evaluation_stopped(
    evaluator: Evaluator,
) -> None:
    """The phase looked like one that ended, with an execution without a result."""
    invalid = Outcome("invalid", ("relay: another request",))
    computer = Computer(*[(NOW, DONE)] * 9, (NOW, invalid))
    states, reason = evaluator.run("F1", computer)
    assert states == ["concluded"] * 9 + ["invalid"]
    assert "there is an invalid execution" in reason


def test_what_is_of_no_phase_has_no_limit(evaluator: Evaluator) -> None:
    """F0 and the experiments of B8.2 have no time of their own in the plan of the phases."""
    keys = [
        Key("e1", group, "a, observed", case, 1)
        for group in ("smoke", "experiment", "final")
        for case in FROZEN.development
    ]
    computer = Computer((timedelta(hours=100), broken("provider: x")), (timedelta(hours=9), DONE))
    states = [outcome.state for _, outcome in evaluator.place.run(keys, computer)]
    assert states == ["interrupted", *["concluded"] * len(keys)]
    assert [evaluator.plan.hours(phase) for phase in phases.PHASES] == [0, 0, 0, 0]
    assert evaluator.run("F1", Computer((NOW, DONE))) == (["concluded"] * 10, "")


def test_the_page_says_which_phase_is_out_of_time(tmp_path: Path) -> None:
    record = Record(tmp_path / "another")
    executions, name = record.place.executions, whole(said := about())
    record.add({case: task(True, 60) for case in CASES[:1]}, said)
    assert not [row for row in record.page()["Fases"] if "extend" in row[0]]
    for case, minutes in ((CASES[1], 402), (CASES[2], 60)):
        key = Key("e1", "baseline", name, case, 1)
        number = executions.begin(key)
        Clock.at += timedelta(minutes=minutes)
        executions.end(key, number, "interrupted", ["provider: cut"])
    rows = record.page()["Fases"]
    assert [row[3] for row in rows[1:3]] == ["6,7 de 6,6", "1,0 de 7,4"]
    [late] = [row[0] for row in rows if "extend" in row[0]]
    assert late.startswith("- **F1 gastou o tempo que tem.**")
    assert "`extend F1`" in late
    record.place.close()


def test_the_time_that_an_attempt_is_running_is_marked(
    evaluator: Evaluator, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(evaluation, "SIGN", 0.01)
    key = evaluator.plan.keys("F1")[0]

    def waits(key: Key, folder: Path) -> Outcome:
        sign = folder / evaluation.ALIVE
        os.utime(sign, (0, 0))
        until = time.monotonic() + 10
        while not sign.stat().st_mtime:
            assert time.monotonic() < until
        return DONE

    [(_, outcome)] = evaluator.place.run([key], waits)
    assert outcome == DONE
    sign = evaluator.place.place(key, 1) / evaluation.ALIVE
    assert sign.stat().st_mode & 0o777 == 0o600
