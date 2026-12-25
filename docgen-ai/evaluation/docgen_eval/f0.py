"""F0: what has to be right before the first real model (plan, sections 5.2 and 11.2).

Every case goes through the whole evaluator twice: with a simulated model that knows the answer,
and with one that makes the mistake that the case expects. The first has to succeed and the second
must not, and both have to be asked the same thing at first.

The record of the last one that passed is in the repository. No real model runs without it.
"""

from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from pathlib import Path
from typing import TYPE_CHECKING, Any

from docgen_eval.case import CASES
from docgen_eval.evaluation import Executions, Key
from docgen_eval.journal import Journal
from docgen_eval.publishing import EXECUTIONS
from docgen_eval.simulated import PREFIX
from docgen_eval.steps import StepCase

if TYPE_CHECKING:
    from docgen_eval.session import Session

KNOWS, MISTAKES = f"{PREFIX}100", f"{PREFIX}0"
RECORD = CASES.parent / "f0"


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


def tried(
    executions: Executions, evaluation: str, names: Iterable[str], steps: Mapping[str, StepCase]
) -> list[Tried]:
    """What the record says of these cases, the last time that each model had them."""
    ends = {
        (key.case, key.configuration.partition("@")[0]): end
        for key, end in executions.concluded().items()
        if (key.evaluation, key.set) == (evaluation, "smoke")
    }
    found = []
    for name in names:
        right, wrong = (ends.get((name, model)) for model in (KNOWS, MISTAKES))
        waits = name in steps and steps[name].agent == "memory"
        found.append(Tried(name, right, wrong, tuple(problems(right, wrong, waits))))
    return found


def passed(
    evaluation: str, cases: Iterable[str], steps: Mapping[str, StepCase], record: Path = RECORD
) -> bool:
    """Whether the whole F0 of this evaluation is in the record, and is as it should be."""
    executions = Executions(Journal(record / EXECUTIONS))
    names = (*cases, *steps)
    return not any(one.problems for one in tried(executions, evaluation, names, steps))


def problems(
    knows: Mapping[str, Any] | None, mistakes: Mapping[str, Any] | None, waits: bool = False
) -> list[str]:
    """What is not as it should be. ``waits`` is for what only a person can say if it is right."""
    if knows is None or mistakes is None:
        return ["an execution has no result"]
    found = []
    if knows["success"] is not (None if waits else True):
        found.append("the right answer was not accepted")
    if mistakes["success"] is not (None if waits else False):
        found.append("the mistake was accepted")
    if not knows["firstRequest"] or knows["firstRequest"] != mistakes["firstRequest"]:
        found.append("the first request was not the same")
    if knows["leaked"] or mistakes["leaked"]:
        found.append("a secret of the case reached the model")
    return found
