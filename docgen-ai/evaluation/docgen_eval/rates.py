"""Rates, intervals and comparisons, from the results of the record (plan, sections 8.3 and 8.4).

The unit is the case: whoever gets a case wrong tends to get it wrong again. So a case with more
executions or more calls does not weigh more than another, and all the intervals count cases.
"""

import math
from collections.abc import Iterable, Mapping, Sequence
from fractions import Fraction
from itertools import product
from statistics import median
from typing import Any

Z = 1.959963984540054
"""Of a normal distribution, for an interval of 95%."""
SUMMARY_FROM = 3
"""With fewer values a median says nothing, and the values themselves are shown (plan, 9.3)."""

type Results = Mapping[str, Sequence[Mapping[str, Any]]]
"""The valid executions of each case, as the record has them."""


def mean(values: Iterable[Fraction]) -> Fraction | None:
    listed = list(values)
    return sum(listed, Fraction()) / len(listed) if listed else None


def by_case(results: Results) -> dict[str, Fraction]:
    """Of each case, the right executions among the valid ones."""
    return {
        case: Fraction(sum(end["success"] is True for end in ends), len(ends))
        for case, ends in results.items()
        if ends
    }


def conformity(results: Results, agent: str | None = None, count: str = "valid") -> Fraction | None:
    """The steps with a valid answer among the ones that got a whole one: by execution, then by
    case, and then all the cases. ``count`` is ``first`` for the ones valid at the first attempt.

    None if no step got a whole answer. That model does not meet the criterion either.
    """
    cases = []
    for ends in results.values():
        executions = []
        for end in ends:
            agents = (end.get("answers") or {}).get("agents") or {}
            counted = [found for name, found in agents.items() if agent in (None, name)]
            if steps := sum(found["steps"] for found in counted):
                executions.append(Fraction(sum(found[count] for found in counted), steps))
        cases.append(mean(executions))
    return mean(case for case in cases if case is not None)


def wilson(rate: Fraction, cases: int) -> tuple[float, float]:
    """The interval of 95% of a rate that is the mean of so many cases."""
    p, share = float(rate), Z**2 / cases
    middle = p + share / 2
    half = Z * math.sqrt(p * (1 - p) / cases + share / (4 * cases))
    return max((middle - half) / (1 + share), 0.0), min((middle + half) / (1 + share), 1.0)


def differences(before: Results, after: Results) -> dict[str, Fraction]:
    """What changed in each case that both have."""
    old, new = by_case(before), by_case(after)
    return {case: new[case] - old[case] for case in old if case in new}


def sign_flip(changes: Iterable[Fraction]) -> Fraction:
    """The exact test: how often the difference would be as large as this one, for either side, if
    in each case it was a matter of luck which of the two did better."""
    moved = [change for change in changes if change]
    seen = abs(sum(moved, Fraction()))
    flips = list(product((1, -1), repeat=len(moved)))
    as_large = sum(
        abs(sum((s * m for s, m in zip(signs, moved, strict=True)), Fraction())) >= seen
        for signs in flips
    )
    return Fraction(as_large, len(flips))


def middle_and_worst(values: Sequence[float]) -> tuple[float, float] | None:
    return (median(values), max(values)) if len(values) >= SUMMARY_FROM else None
