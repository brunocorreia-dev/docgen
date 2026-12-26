"""A reserved case is shown to no real model before the last phase, not even by a step that was
taken from it (plan, sections 5.1 to 5.3)."""

import contextlib
import dataclasses
import errno
import shutil
from collections.abc import Sequence
from pathlib import Path
from types import SimpleNamespace
from typing import Any, cast

import pytest
from conftest import CONFIRMED
from docgen_eval import session as sessions
from docgen_eval.case import TASKS, Case, load_all
from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.execute import Configuration
from docgen_eval.facts import Facts
from docgen_eval.frozen import Frozen, FrozenError, draw
from docgen_eval.journal import Journal
from docgen_eval.phases import PHASES, Candidates, Phases
from docgen_eval.publishing import EXECUTIONS, FACTS
from docgen_eval.session import LAST_PHASE, Session, SessionError, Setting
from docgen_eval.steps import AGENTS, StepCase, load_steps

CASES = load_all()
STEPS = load_steps(CASES)
CLOSED = Frozen.load()
KEPT = CLOSED.reserved[0]
OF_PLANNER = [name for name, step in STEPS.items() if step.agent == "planner"]
OF_EACH = [next(n for n, step in STEPS.items() if step.agent == agent) for agent in AGENTS]
REVIEW = "review-1"
"""The seed of the independent review that found this. It is an example, and nobody chose it for
the list of the repository."""


def taken_from(case: Case, names: Sequence[str]) -> dict[str, StepCase]:
    """The steps of the repository, as if these ones were of another case."""
    return STEPS | {name: dataclasses.replace(STEPS[name], case=case) for name in names}


# ---------- the list ----------


def test_no_step_of_the_repository_shows_a_reserved_case() -> None:
    assert CLOSED.problems(CASES, STEPS) == []
    sources = {step.case.id for step in STEPS.values()}
    assert not sources & set(CLOSED.reserved)
    # Some are of a repository that is only for steps, and nobody draws that one.
    assert sources - CASES.keys()


@pytest.mark.parametrize(
    "names", [OF_PLANNER[:1], OF_PLANNER, OF_EACH], ids=["one", "all of an agent", "one of each"]
)
def test_a_list_does_not_hold_with_the_step_of_a_reserved_case(names: list[str]) -> None:
    [problem] = CLOSED.problems(CASES, taken_from(CASES[KEPT], names))
    said = problem.partition(": ")[2].split(", ")
    # Which ones have to be made again, and not which case is kept.
    assert said == sorted(names)
    assert problem.startswith(f"{len(names)} step")
    assert KEPT not in problem


def test_a_copy_with_another_name_is_the_same_case(tmp_path: Path) -> None:
    copy = Case.load(shutil.copytree(TASKS / KEPT, tmp_path / "another-name"))
    assert CLOSED.problems(CASES, taken_from(copy, OF_EACH[:1]))
    material = next(step.case for step in STEPS.values() if step.case.id not in CASES)
    assert CLOSED.problems(CASES, taken_from(material, OF_EACH)) == []


def test_the_reserved_cases_are_the_ones_of_the_seed() -> None:
    """A mark that changes in the file does not make another list."""
    group = CLOSED.cases[KEPT].group
    other = next(name for name in CLOSED.development if CLOSED.cases[name].group == group)
    changed = {
        name: dataclasses.replace(CLOSED.cases[name], reserved=name == other)
        for name in (KEPT, other)
    }
    list_of_nobody = dataclasses.replace(CLOSED, cases={**CLOSED.cases, **changed})
    [of_the_marks, of_the_steps] = list_of_nobody.problems(CASES, STEPS)
    assert of_the_marks == "the reserved cases are not the ones of the seed"
    assert "show a reserved case" in of_the_steps


def test_the_list_that_there_was_stays_until_the_new_one_is_whole(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    def full(path: Path, text: str, *_: Any) -> None:
        path.write_bytes(text[:20].encode())
        raise OSError(errno.ENOSPC, "no space left on device")

    file = tmp_path / "frozen.json"
    CLOSED.write(file)
    before = file.read_bytes()
    monkeypatch.setattr(Path, "write_text", full)
    with pytest.raises(OSError, match="no space left"):
        dataclasses.replace(CLOSED, seed="another").write(file)
    assert file.read_bytes() == before
    assert list(tmp_path.iterdir()) == [file]


# ---------- a session ----------


@pytest.fixture
def setting(tmp_path: Path) -> Setting:
    """Nobody uses the product or the server before the list is checked."""
    nothing: Any = None
    return Setting(folder=tmp_path / "eval", product=nothing, server=nothing)


def ran(folder: Path, key: Key, *, simulated: bool = False, **end: Any) -> None:
    """An execution that is in the record of a folder, as another list allowed."""
    with contextlib.closing(Workplace(folder)) as place:
        facts = Facts(Journal(folder / FACTS)).add({"provider": {"simulated": simulated}})
        result = {"success": True, "facts": facts, **end}
        list(place.run([key], lambda *_: Outcome("concluded", (), result)))


def test_a_session_does_not_begin_with_a_list_that_shows_a_reserved_case(
    setting: Setting, tmp_path: Path
) -> None:
    """The one that a draw left before anybody looked at the steps."""
    steps = {name: step.sha256 for name, step in STEPS.items()}
    file = tmp_path / "frozen.json"
    Frozen(REVIEW, draw(CASES.values(), REVIEW), steps).write(file)
    with (
        pytest.raises(SessionError, match="6 steps show a reserved case before the last phase"),
        Session(dataclasses.replace(setting, frozen=file)),
    ):
        pass
    assert not setting.folder.exists()


@pytest.mark.parametrize(
    ("case", "end"),
    [(KEPT, {}), ("planner-of-before", {"agent": "planner", "source": KEPT})],
    ids=["the case", "a step of it"],
)
def test_a_session_does_not_go_on_from_results_that_showed_a_reserved_case(
    setting: Setting, case: str, end: dict[str, Any]
) -> None:
    """The draw was made somewhere else, where nobody knew of these results."""
    ran(setting.folder, Key("e1", "baseline", "a model", case, 1), **end)
    before = (setting.folder / EXECUTIONS).read_bytes()
    with (
        pytest.raises(SessionError, match="a real model already had what is reserved now") as said,
        Session(setting),
    ):
        pass
    assert (setting.folder / EXECUTIONS).read_bytes() == before
    assert KEPT not in str(said.value)


@pytest.mark.parametrize(
    ("asked", "simulated"),
    [
        (Key("e1", "smoke", "a model", KEPT, 1), True),
        (Key("e1", LAST_PHASE, "a model", KEPT, 1), False),
        (Key("e1", "baseline", "a model", CLOSED.development[0], 1), False),
    ],
    ids=["simulated", "in the last phase", "not reserved"],
)
def test_a_session_goes_on_from_what_the_plan_allows(
    setting: Setting, monkeypatch: pytest.MonkeyPatch, asked: Key, simulated: bool
) -> None:
    class GoesOn(Exception):
        """The list and the results were taken."""

    def inference(*_: Any) -> None:
        raise GoesOn

    ran(setting.folder, asked, simulated=simulated)
    monkeypatch.setattr(sessions, "Inference", inference)
    with pytest.raises(GoesOn), Session(setting):
        pass


# ---------- an execution ----------


def opened(setting: Setting, *, simulated: bool = False) -> Session:
    """A session that already passed every check, and whose steps are not the ones it checked."""
    session, unknown = Session(setting), SimpleNamespace(simulated=simulated)
    session.inference = SimpleNamespace(provider=unknown)  # type: ignore[assignment]
    session.f0_passed = True
    session.steps = taken_from(CASES[KEPT], OF_EACH)
    return session


@pytest.mark.parametrize("name", ["smoke", "baseline", "controlled", "experiment", "final"])
def test_the_step_of_a_reserved_case_waits_as_the_case_does(setting: Setting, name: Any) -> None:
    session = opened(setting)
    for case in (KEPT, *OF_EACH):
        with pytest.raises(FrozenError, match="only runs with a real model in the last phase"):
            next(session.run([Key("e1", name, "a model", case, 1)]))
    other = next(step for step in STEPS if step not in OF_EACH)
    allowed = [Key("e1", name, "a model", case, 1) for case in (CLOSED.development[0], other)]
    assert session.refused(allowed) == []
    assert not setting.folder.exists()


def test_a_simulated_model_may_have_any_case(setting: Setting) -> None:
    """F0 needs all of them, and nobody learns anything about a model from it."""
    session = opened(setting, simulated=True)
    assert session.refused([Key("e1", "smoke", "a model", c, 1) for c in (*CASES, *STEPS)]) == []


def test_a_phase_does_not_reach_the_step_of_a_reserved_case(setting: Setting) -> None:
    session, nothing = opened(setting), cast(Any, None)
    session.configurations = {
        f"a model {controlled}": Configuration(
            nothing, controlled, facts="its facts", digest="a" * 64
        )
        for controlled in (False, True)
    }
    answers = {"agents": {"planner": {"steps": 1, "valid": 1, "first": 1}}}
    end = {"success": True, "failure": None, "ended": "finished", "answers": answers}
    end |= CONFIRMED
    with contextlib.closing(Workplace(setting.folder)) as place:
        session.workplace = place
        session._execute = lambda *_: Outcome("concluded", (), end)  # type: ignore[method-assign]
        plan = Phases(
            *("e1", place.executions, CLOSED, tuple(STEPS), Candidates(("a model",), ())),
            configuration=lambda model, controlled: f"{model} {controlled}",
        )
        for phase in PHASES[:-1]:
            assert list(plan.run(phase, session.run))
        with pytest.raises(FrozenError, match="only runs with a real model in the last phase"):
            list(plan.run("F4", session.run))
        assert not {key.case for key, _ in place.executions.all()} & {KEPT, *OF_EACH}
