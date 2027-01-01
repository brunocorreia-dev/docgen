"""When F0 passed: no real model runs before that (plan, sections 5.2 and 11.4)."""

from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from conftest import CONFIRMED
from docgen_eval import f0
from docgen_eval.case import load_all
from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.steps import load_steps

CASES = ("one", "two")
STEPS: Any = {"plan-one": SimpleNamespace(agent="planner"), "note": SimpleNamespace(agent="memory")}
NAMES = (*CASES, *STEPS)


def record(
    folder: Path, names: tuple[str, ...] = NAMES, product: str = "a product", **changed: Any
) -> Path:
    """An F0 as it should be, but for what is ``changed`` in the results of the first case, of the
    model that is named."""
    place = Workplace(folder)

    def execute(key: Key, _: Path) -> Outcome:
        model = "knows" if key.configuration.startswith(f"{f0.KNOWS}@") else "mistakes"
        success = None if key.case == "note" else model == "knows"
        end = {"success": success, "firstRequest": f"of {key.case}", "leaked": [], **CONFIRMED}
        if key.case == "one":
            end |= changed.get(model, {})
        return Outcome("concluded", (), end)

    models = [f"{model}@0123456789ab observed {product}" for model in (f0.KNOWS, f0.MISTAKES)]
    keys = [Key("e1", "smoke", model, name, 1) for name in names for model in models]
    assert len(list(place.run(keys, execute))) == len(keys)
    place.close()
    return folder


def test_the_whole_of_it_has_to_be_as_it_should(tmp_path: Path) -> None:
    folder = record(tmp_path / "f0")
    assert f0.passed("e1", CASES, STEPS, folder)
    # Another evaluator, or other cases, have an F0 of their own.
    assert not f0.passed("e2", CASES, STEPS, folder)
    assert not f0.passed("e1", (*CASES, "three"), STEPS, folder)
    assert not f0.passed("e1", CASES, STEPS, tmp_path / "nothing")
    assert not f0.passed("e1", CASES, STEPS, record(tmp_path / "less", NAMES[:-1]))


@pytest.mark.parametrize(
    ("changed", "problem"),
    [
        ({"knows": {"success": False}}, "the right answer was not accepted"),
        ({"mistakes": {"success": True}}, "the mistake was accepted"),
        ({"mistakes": {"firstRequest": "of another"}}, "the first request was not the same"),
        ({"knows": {"leaked": ["a token"]}}, "a secret of the case reached the model"),
        ({"mistakes": {"identity": None}}, "nobody confirmed which model answered"),
        (
            {"knows": {"identity": {"state": "same", "expected": "a" * 64, "loaded": "b" * 64}}},
            "nobody confirmed which model answered",
        ),
    ],
)
def test_one_case_that_is_not_right_is_enough(
    tmp_path: Path, changed: dict[str, Any], problem: str
) -> None:
    folder = record(tmp_path / "f0", **changed)
    assert not f0.passed("e1", CASES, STEPS, folder)
    executions = f0.Executions(f0.Journal(folder / f0.EXECUTIONS))
    found = {one.case: one.problems for one in f0.tried(executions, "e1", NAMES, STEPS)}
    assert found == {"one": (problem,), "two": (), "plan-one": (), "note": ()}


def test_the_halves_of_two_are_not_a_whole_one(tmp_path: Path) -> None:
    """Every case is there, and no DocGen had all of them."""
    folder = tmp_path / "f0"
    record(folder, NAMES[:2])
    record(folder, NAMES[2:], product="another product")
    assert not f0.passed("e1", CASES, STEPS, folder)
    # Nor is one with a model of each.
    record(folder, NAMES[2:])
    assert f0.passed("e1", CASES, STEPS, folder)


def test_what_is_known_to_be_wrong_with_one_docgen_is_not_hidden_by_another(
    tmp_path: Path,
) -> None:
    folder = tmp_path / "f0"
    record(folder, NAMES[:1], product="another product", mistakes={"success": True})
    record(folder)
    assert not f0.passed("e1", CASES, STEPS, folder)


def test_what_only_began_with_another_docgen_says_nothing_against_it(tmp_path: Path) -> None:
    folder = record(tmp_path / "f0")
    record(folder, NAMES[1:2], product="another product")
    assert f0.passed("e1", CASES, STEPS, folder)


def test_who_asks_for_the_cases_of_f0_says_of_which_one(tmp_path: Path) -> None:
    folder = record(tmp_path / "f0")
    record(folder, product="another product", knows={"success": False})
    executions = f0.Executions(f0.Journal(folder / f0.EXECUTIONS))
    with pytest.raises(f0.EvaluationError, match="more than one"):
        f0.tried(executions, "e1", NAMES, STEPS)
    pairs = [
        tuple(f"{model}@0123456789ab observed {product}" for model in (f0.KNOWS, f0.MISTAKES))
        for product in ("a product", "another product")
    ]
    wrong = [
        [one.case for one in f0.tried(executions, "e1", NAMES, STEPS, pair) if one.problems]
        for pair in pairs
    ]
    assert wrong == [[], ["one"]]


def test_the_one_of_the_repository_is_whole() -> None:
    """It may be of an earlier evaluator: only a real model needs one of the evaluator of today."""
    cases = load_all()
    executions = f0.Executions(f0.Journal(f0.RECORD / f0.EXECUTIONS))
    [evaluation] = {key.evaluation for key in executions.concluded()}
    assert f0.passed(evaluation, cases, load_steps(cases))


def test_nobody_but_a_person_says_that_a_note_is_right() -> None:
    end = {"success": True, "firstRequest": "the same", "leaked": [], **CONFIRMED}
    assert f0.problems(end, {**end, "success": False}) == []
    assert f0.problems(end, end, waits=True) == [
        "the right answer was not accepted",
        "the mistake was accepted",
    ]
