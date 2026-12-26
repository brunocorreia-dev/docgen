"""What each phase of B8.1 runs, whom it leaves out and when it stops (plan, 11.2 and 11.3)."""

import dataclasses
import time
from collections import Counter
from collections.abc import Callable, Iterator, Mapping, Sequence
from pathlib import Path
from typing import Any

import pytest
from conftest import CONFIRMED
from docgen_eval import phases
from docgen_eval.case import load_all
from docgen_eval.evaluation import EvaluationError, Key, Outcome, Workplace
from docgen_eval.frozen import Frozen, draw
from docgen_eval.phases import Candidates, PhaseError, Phases
from docgen_eval.provider import NOT_LOADED, OUT_OF_MEMORY

STEPS = {"planner-one": "", "memory-one": ""}
FROZEN = Frozen("a seed", draw(load_all().values(), "a seed"), STEPS)
CANDIDATES = Candidates(small=("a", "b", "c"), medium=("big", "bigger"))
HARDWARE = {"origin": "hardware", "stoppedBy": "hardware"}


def ended(right: bool = True, *, first: int = 9, seconds: float = 60, **others: Any) -> Outcome:
    answers = {"agents": {"planner": {"steps": 10, "valid": first, "first": first}}}
    end = {"success": right, "failure": None, "ended": "finished", "answers": answers}
    return Outcome("concluded", (), {**end, "seconds": {"total": seconds}, **CONFIRMED, **others})


def no_result(why: str, how: str = "not begun") -> Outcome:
    end = {"success": False, "failure": why, "ended": how, **HARDWARE}
    return Outcome("concluded", (), {**end, **CONFIRMED})


@pytest.fixture
def place(tmp_path: Path) -> Iterator[Workplace]:
    place = Workplace(tmp_path / "eval")
    yield place
    place.close()


@pytest.fixture
def plan(place: Workplace) -> Phases:
    def name(model: str, controlled: bool) -> str:
        return f"{model}, {'controlled' if controlled else 'observed'}"

    return Phases("e1", place.executions, FROZEN, tuple(STEPS), CANDIDATES, name)


type Answers = Callable[[str, str], Outcome]
"""What a model gives for a case."""


def run(place: Workplace, plan: Phases, phase: phases.Phase, answers: Answers) -> list[Key]:
    def execute(key: Key, _: Path) -> Outcome:
        return answers(key.configuration.partition(",")[0], key.case)

    return [key for key, _ in plan.run(phase, lambda keys: place.run(keys, execute))]


def test_the_phases_have_the_executions_of_the_plan(place: Workplace, plan: Phases) -> None:
    def answers(model: str, case: str) -> Outcome:
        return ended(model == "b")

    ran = {phase: run(place, plan, phase, answers) for phase in phases.PHASES}
    assert [len(keys) for keys in ran.values()] == [10, 18, 16, 8 + len(STEPS)]
    assert all(len(set(keys)) == len(keys) for keys in ran.values())
    assert plan.reference() == "b"

    baseline = [key for phase in ("F1", "F2", "F3") for key in ran[phase]]
    assert {key.set for key in baseline} == {"baseline"}
    # The triage is the first of the three repetitions of the model that goes on.
    of_reference = [key for key in baseline if key.configuration == "b, observed"]
    assert Counter(key.case for key in of_reference) == dict.fromkeys(FROZEN.development, 3)
    assert {key.set for key in ran["F4"]} == {"controlled"}
    assert {key.configuration for key in ran["F4"]} == {"b, controlled"}
    assert not {key.case for keys in ran.values() for key in keys} & set(FROZEN.reserved)
    # Nothing is left, so the same command does nothing.
    assert [run(place, plan, phase, answers) for phase in phases.PHASES] == [[], [], [], []]


def test_a_phase_goes_on_from_where_it_was(place: Workplace, plan: Phases) -> None:
    started = plan.run("F1", lambda keys: place.run(keys, lambda *_: ended()))
    first = [next(started)[0] for _ in range(4)]
    started.close()
    rest = run(place, plan, "F1", lambda *_: ended())
    assert len(rest) == 6
    assert [*first, *rest] == plan.keys("F1")
    # Every model had the first case before any had the second.
    assert [key.case for key in plan.keys("F1")] == [case for case in plan.smoke for _ in range(5)]


def test_no_phase_begins_before_the_one_before_it_ends(place: Workplace, plan: Phases) -> None:
    with pytest.raises(PhaseError, match="F2 comes after F1"):
        run(place, plan, "F2", lambda *_: ended())
    run(place, plan, "F1", lambda *_: ended())
    with pytest.raises(PhaseError, match="F4 comes after F2"):
        run(place, plan, "F4", lambda *_: ended())
    assert Counter(key.case for key, _ in place.executions.all()) == dict.fromkeys(plan.smoke, 5)


@pytest.mark.parametrize(
    ("answers", "reason"),
    [
        (lambda case: no_result(OUT_OF_MEMORY), OUT_OF_MEMORY),
        (lambda case: no_result(NOT_LOADED), NOT_LOADED),
        # Once is enough for what the machine does not have, and both for what is only slow.
        (lambda case: ended() if case == ONE else no_result(OUT_OF_MEMORY), OUT_OF_MEMORY),
        (lambda case: no_result("", "time"), "hardware: no execution ended in time"),
        (lambda case: ended() if case == ONE else no_result("", "time"), None),
        (lambda case: ended(False), None),
    ],
)
def test_who_does_not_go_on_after_the_first_phase(
    place: Workplace, plan: Phases, answers: Callable[[str], Outcome], reason: str | None
) -> None:
    run(place, plan, "F1", lambda model, case: answers(case) if model == "a" else ended())
    assert plan.eliminated("a") == reason
    assert plan.survivors() == (["a", "b", "c"] if reason is None else ["b", "c"])
    assert len(plan.keys("F2")) == 6 * len(plan.survivors())


ONE = FROZEN.development[0]


@pytest.mark.parametrize(
    ("models", "reference"),
    [
        ({"a": ended(False), "b": ended(False), "c": ended(True)}, "c"),
        ({"a": ended(first=8), "b": ended(first=9), "c": ended(first=7)}, "b"),
        ({"a": ended(seconds=90), "b": ended(seconds=80), "c": ended(seconds=70)}, "c"),
        (
            {"a": ended(False, first=9), "b": ended(True, first=1, seconds=900), "c": ended(False)},
            "b",
        ),
        # Nobody got anything right. The baseline is 0%, which is a result as well.
        ({"a": ended(False), "b": ended(False), "c": ended(False)}, "a"),
    ],
)
def test_the_reference_is_who_does_more_then_better_then_faster(
    place: Workplace, plan: Phases, models: Mapping[str, Outcome], reference: str
) -> None:
    for phase in ("F1", "F2"):
        run(place, plan, phase, lambda model, _: models.get(model, ended()))
    assert plan.reference() == reference


def timed(place: Workplace, plan: Phases, ran: Mapping[str, Sequence[tuple[str, float]]]) -> None:
    """The triage of models that do equally well, with where and how long each one ran a case, in
    the order of the cases."""

    def answers(model: str, case: str) -> Outcome:
        if model not in ran:
            return ended(False)
        where, seconds = ran[model][FROZEN.development.index(case)]
        return ended(seconds=seconds, where=where)

    for phase in ("F1", "F2"):
        run(place, plan, phase, answers)


def test_a_tie_is_not_decided_by_the_times_of_two_processors(
    place: Workplace, plan: Phases
) -> None:
    """The time of one does not hold for the other (plan, 7.5 and 9.1). Where both ran the same
    case, "b" was the slower one: what makes it look faster is the machine of the rest."""
    plan = dataclasses.replace(plan, processor=lambda end: end["where"])
    timed(
        place,
        plan,
        {
            "a": [*[("slow", 100)] * 3, *[("slow", 100)] * 5],
            "b": [*[("slow", 120)] * 3, *[("fast", 20)] * 5],
        },
    )
    assert plan.reference() == "a"


def test_a_tie_waits_if_no_case_ran_in_the_same_processor(place: Workplace, plan: Phases) -> None:
    plan = dataclasses.replace(plan, processor=lambda end: end["where"])
    timed(place, plan, {"a": [("slow", 100)] * 8, "b": [("fast", 20)] * 8})
    with pytest.raises(PhaseError, match="nothing says which one is the reference"):
        plan.reference()
    with pytest.raises(PhaseError, match="a and b did equally well"):
        run(place, plan, "F3", lambda *_: ended())


@pytest.mark.parametrize(("video", "decided"), [(0, True), (40, False), (100, False)])
def test_results_of_cpu_and_of_gpu_do_not_choose_the_reference_together(
    place: Workplace, plan: Phases, video: int, decided: bool
) -> None:
    """They are separate results, and nobody measured that they are alike (plan, 9.1)."""

    def answers(model: str, case: str) -> Outcome:
        part = video if case == ONE and model == "a" else 0
        return ended(model == "a", load={"bytes": 100, "video_bytes": part})

    for phase in ("F1", "F2"):
        run(place, plan, phase, answers)
    if decided:
        assert plan.reference() == "a"
    else:
        with pytest.raises(PhaseError, match="a was in the memory of the video card in some"):
            plan.reference()


def test_a_result_that_nobody_confirmed_decides_nothing(place: Workplace, plan: Phases) -> None:
    """An old one may be of another model than the one of its name (plan, 6.4). It does not take
    that model out of the triage, and does not make it the reference."""

    def answers(model: str, _: str) -> Outcome:
        old = {"a": ended(True), "b": no_result(NOT_LOADED)}.get(model)
        if old is None:
            return ended(False)
        return dataclasses.replace(old, result={**old.result, "identity": None})

    for phase in phases.TRIAGE:
        run(place, plan, phase, answers)
    assert plan.survivors() == ["a", "b", "c"]
    assert plan.reference() == "c"


def test_who_has_no_time_does_not_win_by_it(place: Workplace, plan: Phases) -> None:
    """What has nothing to say how long it took was taken for the fastest of all."""
    right = ended().result
    untimed = Outcome("concluded", (), {n: v for n, v in right.items() if n != "seconds"})
    for phase in ("F1", "F2"):
        run(place, plan, phase, lambda model, _: untimed if model == "b" else ended(model == "a"))
    with pytest.raises(PhaseError, match="a and b did equally well"):
        plan.reference()


def test_with_no_model_left_there_is_nothing_to_compare(place: Workplace, plan: Phases) -> None:
    run(place, plan, "F1", lambda *_: no_result(OUT_OF_MEMORY))
    assert run(place, plan, "F2", lambda *_: ended()) == []
    with pytest.raises(PhaseError, match="no small model"):
        run(place, plan, "F3", lambda *_: ended())


def test_a_phase_that_takes_too_long_waits_for_a_person(
    place: Workplace, plan: Phases, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(phases, "HOURS", {**phases.HOURS, "F1": 1e-9})
    started = plan.run("F1", lambda keys: place.run(keys, slowly))
    next(started)
    with pytest.raises(PhaseError, match="F1 took more than"):
        next(started)
    place.executions.extend("e1", "F1", 1, "the machine was busy with something else")
    rest = [key for key, _ in plan.run("F1", lambda keys: place.run(keys, slowly))]
    assert len(rest) == 9
    # The other phases, and the other evaluations, did not get more time.
    assert plan.limit("F2") == pytest.approx(1.5 * 4.9)
    assert place.executions.more("e2", "F1") == 0


def slowly(*_: object) -> Outcome:
    time.sleep(0.005)
    return ended()


def test_what_stops_an_evaluation_stops_its_phases(place: Workplace, plan: Phases) -> None:
    ran = []

    def execute(key: Key, _: Path) -> Outcome:
        ran.append(key)
        return Outcome("invalid", ("initial state: notes",))

    for _ in range(2):
        with pytest.raises(EvaluationError, match="invalid execution"):
            list(plan.run("F1", lambda keys: place.run(keys, execute)))
    assert len(ran) == 1


def test_the_candidates_are_the_ones_of_the_plan() -> None:
    names = Candidates.load()
    assert (len(names.small), len(names.medium)) == (3, 2)
