"""F0: what has to be right before the first real model (plan, sections 5.2 and 11.2).

Every case goes through the whole evaluator twice: with a simulated model that knows the answer,
and with one that makes the mistake that the case expects. The first has to succeed and the second
must not, and both have to be asked the same thing at first.

The record of the last one that passed is in the repository. No real model runs without it.
"""

from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from itertools import product
from pathlib import Path
from typing import TYPE_CHECKING, Any

from docgen_eval.case import CASES
from docgen_eval.evaluation import EvaluationError, Executions, Key, confirmed
from docgen_eval.journal import Journal
from docgen_eval.publishing import EXECUTIONS
from docgen_eval.simulated import PREFIX
from docgen_eval.steps import StepCase

if TYPE_CHECKING:
    from docgen_eval.session import Session

KNOWS, MISTAKES = f"{PREFIX}100", f"{PREFIX}0"
RECORD = CASES.parent / "f0"
MISSING = "an execution has no result"

type Pair = tuple[str | None, str | None]
"""The configurations of the model that knows the answer and of the one that makes the mistake,
with the same DocGen."""


@dataclass(frozen=True)
class Tried:
    case: str
    knows: Mapping[str, Any] | None
    """The result of the model that knows the answer."""
    mistakes: Mapping[str, Any] | None
    problems: tuple[str, ...]


def keys(session: "Session", cases: Iterable[str] = ()) -> list[Key]:
    """These cases and steps, or all of them, also the reserved ones: nobody learns anything about
    a model from them here."""
    names = [session.configuration(model) for model in (KNOWS, MISTAKES)]
    return [
        Key(session.evaluation, "smoke", name, case, 1)
        for case in list(cases) or (*session.cases, *session.steps)
        for name in names
    ]


def pairs(executions: Executions, evaluation: str) -> list[Pair]:
    """Of each DocGen that had F0, even if only one of the models has results."""
    names = dict.fromkeys(
        key.configuration
        for key in executions.concluded()
        if (key.evaluation, key.set) == (evaluation, "smoke")
    )

    def of(model: str, rest: str) -> list[str | None]:
        return [n for n in names if n.startswith(f"{model}@") and _rest(n) == rest] or [None]

    return [
        pair
        for rest in dict.fromkeys(map(_rest, names))
        for pair in product(of(KNOWS, rest), of(MISTAKES, rest))
    ]


def _rest(configuration: str) -> str:
    """Everything but the model."""
    return configuration.partition(" ")[2]


def tried(
    executions: Executions,
    evaluation: str,
    names: Iterable[str],
    steps: Mapping[str, StepCase],
    pair: Pair | None = None,
) -> list[Tried]:
    """What the record says of these cases with one DocGen, that has to be named if there are more
    of them: the half of one and the half of another are not a whole F0."""
    if pair is None:
        known = pairs(executions, evaluation)
        if len(known) > 1:
            raise EvaluationError("more than one DocGen had F0: say of which one")
        [pair] = known or [(None, None)]
    found = []
    for name in names:
        right, wrong = (
            executions.result(Key(evaluation, "smoke", of, name, 1)) if of else None for of in pair
        )
        waits = name in steps and steps[name].agent == "memory"
        found.append(Tried(name, right, wrong, tuple(problems(right, wrong, waits))))
    return found


def passed(
    evaluation: str, cases: Iterable[str], steps: Mapping[str, StepCase], record: Path = RECORD
) -> bool:
    """Whether the whole F0 of this evaluation is in the record, with the same DocGen, and is as it
    should be. What went wrong with another DocGen says that the evaluator is not right."""
    executions = Executions(Journal(record / EXECUTIONS))
    names = (*cases, *steps)
    found = [
        {
            problem
            for one in tried(executions, evaluation, names, steps, pair)
            for problem in one.problems
        }
        for pair in pairs(executions, evaluation)
    ]
    return set() in found and set().union(*found) <= {MISSING}


def problems(
    knows: Mapping[str, Any] | None, mistakes: Mapping[str, Any] | None, waits: bool = False
) -> list[str]:
    """What is not as it should be. ``waits`` is for what only a person can say if it is right."""
    found = []
    if knows is None or mistakes is None:
        found.append(MISSING)
    if knows and knows["success"] is not (None if waits else True):
        found.append("the right answer was not accepted")
    if mistakes and mistakes["success"] is not (None if waits else False):
        found.append("the mistake was accepted")
    if knows and mistakes:
        asked = knows["firstRequest"]
        if not asked or asked != mistakes["firstRequest"]:
            found.append("the first request was not the same")
    if any(end and end["leaked"] for end in (knows, mistakes)):
        found.append("a secret of the case reached the model")
    if any(end and not confirmed(end) for end in (knows, mistakes)):
        found.append("nobody confirmed which model answered")
    return found
