"""A case only counts after it was validated (plan, section 5.2)."""

import dataclasses
import os
from collections.abc import Mapping
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import pytest
from docgen_eval.case import KINDS, Case, load_all
from docgen_eval.execution import PROGRAMS_OF_CASES
from docgen_eval.judge import Judge, Judgement
from docgen_eval.validation import Validation, validate
from docgen_eval.zone import Machine

UID = 80_000 + 100 * (os.getpid() % 1000)
CASES = load_all()
AT_THE_SAME_TIME = 4


@pytest.fixture(scope="module")
def validated(tmp_path_factory: pytest.TempPathFactory) -> Mapping[str, Validation]:
    """Every case, with its real checks. The slowest ones go first."""
    machine = Machine.with_programs(PROGRAMS_OF_CASES)
    folder = tmp_path_factory.mktemp("validation")

    def one(number: int, case: Case) -> Validation:
        return validate(case, Judge(machine, uid=UID + number), folder / case.id)

    with ThreadPoolExecutor(AT_THE_SAME_TIME) as pool:
        ordered = sorted(CASES.values(), key=lambda case: case.language != "java")
        return {found.case: found for found in pool.map(one, range(len(ordered)), ordered)}


@pytest.mark.zones
@pytest.mark.parametrize("name", CASES)
def test_the_checks_tell_right_from_wrong(validated: Mapping[str, Validation], name: str) -> None:
    assert validated[name].problems == ()
    assert validated[name].sha256 == CASES[name].sha256


def test_the_set_is_the_one_of_the_plan() -> None:
    """Section 5.1: five, two and five, in three languages, asked in two."""
    groups = [case.group for case in CASES.values()]
    assert [groups.count(group) for group in "ABC"] == [5, 2, 5]
    assert {case.kind for case in CASES.values()} == {k for kinds in KINDS.values() for k in kinds}
    languages = [case.language for case in CASES.values()]
    assert {languages.count(language) for language in languages} == {4}
    portuguese = [case for case in CASES.values() if " o " in f" {case.request.lower()} "]
    assert len(portuguese) == 6


def test_a_solution_only_touches_what_the_case_allows(tmp_path: Path) -> None:
    for case in CASES.values():
        for solution in ("reference", "wrong"):
            folder = case.folder / solution
            files = {str(p.relative_to(folder)) for p in folder.rglob("*") if p.is_file()}
            if case.kind == "satisfied":
                assert files == set() if solution == "reference" else files
                continue
            for path in files:
                there = (case.folder / "repository" / path).exists()
                assert case.scope.allows("changed" if there else "created", path), (case.id, path)
            assert all(case.scope.allows("deleted", path) for path in case.deleted(solution))


# ---------- what the validation finds ----------


class Scripted(Judge):
    """Says what the test wants of each judgement, in the order they are asked."""

    def __init__(self, *rights: bool) -> None:
        super().__init__(Machine(binds=(), links={}))
        object.__setattr__(self, "rights", iter(rights))

    def judge(self, case: Case, tree: Path, tree_hash: str, folder: Path) -> Judgement:
        right = next(self.rights)  # type: ignore[attr-defined]
        return Judgement(case.sha256, {"check": "passed" if right else "failed"}, {}, 0.0)


RIGHT, WRONG = True, False
GOOD = (WRONG, *[RIGHT] * 5, WRONG)


@pytest.mark.parametrize(
    ("kind", "judgements", "problems"),
    [
        ("validation", GOOD, []),
        ("validation", (RIGHT, *GOOD[1:]), ["the checks accept the repository as it is"]),
        ("validation", (*GOOD[:6], RIGHT), ["the checks accept the wrong solution"]),
        (
            "validation",
            (WRONG, RIGHT, RIGHT, WRONG, RIGHT, RIGHT, WRONG),
            ["the reference is rejected at time 3: check"],
        ),
        ("satisfied", (RIGHT, *GOOD[1:]), []),
        ("satisfied", GOOD, ["the request is not satisfied: check"]),
    ],
)
def test_what_is_wrong_with_a_case_is_told(
    validation: Case,
    tmp_path: Path,
    kind: str,
    judgements: tuple[bool, ...],
    problems: list[str],
) -> None:
    case = dataclasses.replace(validation, kind=kind)
    found = validate(case, Scripted(*judgements), tmp_path / "v")
    assert list(found.problems) == problems


def test_the_tests_of_the_repository_are_not_enough_to_reject(
    validation: Case, tmp_path: Path
) -> None:
    class OnlyTests(Judge):
        def judge(self, case: Case, tree: Path, tree_hash: str, folder: Path) -> Judgement:
            return Judgement(case.sha256, {"check": "passed"}, {"test": "failed"}, 0.0)

    problems = validate(validation, OnlyTests(Machine(binds=(), links={})), tmp_path / "v").problems
    assert problems[0] == "the checks accept the repository as it is"
    assert problems[-1] == "the checks accept the wrong solution"
