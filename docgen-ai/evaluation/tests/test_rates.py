"""The numbers of the report, against the ones that the plan gives (sections 8.3 to 8.5)."""

from collections.abc import Mapping, Sequence
from fractions import Fraction
from typing import Any

import pytest
from docgen_eval.rates import (
    by_case,
    conformity,
    differences,
    mean,
    middle_and_worst,
    sign_flip,
    wilson,
)


def ended(right: bool | None, **agents: tuple[int, int, int]) -> dict[str, Any]:
    names = ("steps", "valid", "first")
    counts = {name: dict(zip(names, given, strict=True)) for name, given in agents.items()}
    return {"success": right, "answers": {"agents": counts}}


def test_a_case_with_more_executions_does_not_weigh_more() -> None:
    results = {"a": [ended(True)] * 9 + [ended(False)], "b": [ended(False)], "c": []}
    assert by_case(results) == {"a": Fraction(9, 10), "b": Fraction(0)}
    assert mean(by_case(results).values()) == Fraction(9, 20)
    assert mean([]) is None


def test_conformity_goes_by_execution_and_then_by_case() -> None:
    results = {
        "a": [
            ended(True, planner=(2, 2, 1), executor=(2, 1, 1)),  # 3/4
            ended(True, planner=(1, 1, 1)),  # 1
        ],
        "b": [ended(False, planner=(4, 1, 0)), ended(False, planner=(0, 0, 0))],  # 1/4
    }
    assert conformity(results) == (Fraction(7, 8) + Fraction(1, 4)) / 2
    assert conformity(results, "executor") == Fraction(1, 2)
    assert conformity(results, count="first") == (Fraction(3, 4) + 0) / 2
    # No step of this agent, or no whole answer at all: there is nothing to divide.
    assert conformity(results, "reviewer") is None
    assert conformity({"a": [ended(False, planner=(0, 0, 0))], "b": [{"success": False}]}) is None


@pytest.mark.parametrize(
    ("rate", "cases", "low", "high"),
    [(Fraction(7, 10), 12, 42, 88), (Fraction(1, 2), 4, 15, 85)],
)
def test_the_intervals_of_the_plan(rate: Fraction, cases: int, low: int, high: int) -> None:
    assert [round(100 * limit) for limit in wilson(rate, cases)] == [low, high]


def test_an_interval_does_not_leave_the_scale() -> None:
    for rate in (Fraction(0), Fraction(1)):
        low, high = wilson(rate, 8)
        assert 0 <= low <= float(rate) <= high <= 1
        assert high - low > 0.3


def test_only_the_cases_that_both_have_are_compared() -> None:
    def results(**rights: Sequence[bool]) -> Mapping[str, Any]:
        return {case: [ended(right) for right in given] for case, given in rights.items()}

    before = results(a=[False], b=[True, False], c=[True])
    after = results(a=[True, True, False], b=[True], d=[True])
    assert differences(before, after) == {"a": Fraction(2, 3), "b": Fraction(1, 2)}


def test_the_chance_of_a_difference() -> None:
    def chance(*changes: int) -> Fraction:
        return sign_flip(map(Fraction, changes))

    assert chance() == chance(0, 0) == 1
    assert chance(1) == 1
    # Six cases that all improve are the fewest that show a difference at 5%.
    assert chance(*[1] * 5) == Fraction(2, 32)
    assert chance(*[1] * 6) == Fraction(2, 64)
    assert chance(*[1] * 6, 0, 0) == Fraction(2, 64)
    assert chance(1, 1, 1, -1) == Fraction(10, 16)
    assert chance(-1, -1, -1, 1) == Fraction(10, 16)


def test_few_values_have_no_summary() -> None:
    assert middle_and_worst([1.0, 2.0]) is None
    assert middle_and_worst([3.0, 1.0, 9.0]) == (3.0, 9.0)
