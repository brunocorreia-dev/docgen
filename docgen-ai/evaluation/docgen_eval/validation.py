"""A case only counts after it was validated (plan, section 5.2).

The hidden checks have to reject the repository as it is, unless the request was already satisfied,
to accept the reference solution five times in a row and to reject the wrong one.
"""

import shutil
from collections.abc import Iterator
from dataclasses import dataclass
from pathlib import Path

from docgen_eval.case import Case, Solution
from docgen_eval.journal import private_folder
from docgen_eval.judge import Judge, Judgement
from docgen_eval.manifest import scan, tree_sha256

IN_A_ROW = 5


@dataclass(frozen=True)
class Validation:
    case: str
    sha256: str
    problems: tuple[str, ...]


def validate(case: Case, judge: Judge, folder: Path) -> Validation:
    """Judges the repository and the two solutions of a case, in a new private folder."""
    return Validation(case.id, case.sha256, tuple(_problems(case, judge, private_folder(folder))))


def _problems(case: Case, judge: Judge, folder: Path) -> Iterator[str]:
    original = _judged(case, judge, folder / "original")
    if case.kind == "satisfied":
        if not original.right:
            yield f"the request is not satisfied: {_not_passed(original)}"
    elif not _rejected(original):
        yield "the checks accept the repository as it is"
    for number in range(1, IN_A_ROW + 1):
        reference = _judged(case, judge, folder / f"reference-{number}", "reference")
        if not reference.right:
            yield f"the reference is rejected at time {number}: {_not_passed(reference)}"
    if not _rejected(_judged(case, judge, folder / "wrong", "wrong")):
        yield "the checks accept the wrong solution"


def _rejected(judgement: Judgement) -> bool:
    """By a hidden check. The tests of the repository are not enough to tell."""
    return any(outcome != "passed" for outcome in judgement.checks.values())


def _not_passed(judgement: Judgement) -> str:
    outcomes = {**judgement.checks, **judgement.tests}
    return ", ".join(name for name, outcome in outcomes.items() if outcome != "passed")


def _judged(case: Case, judge: Judge, folder: Path, solution: Solution | None = None) -> Judgement:
    tree = private_folder(folder) / "repository"
    tree.mkdir()
    try:
        case.write_repository(tree)
        if solution:
            case.solve(tree, solution)
        return judge.judge(case, tree, tree_sha256(scan(tree, judge.disk)), folder / "judgement")
    finally:
        shutil.rmtree(tree)
