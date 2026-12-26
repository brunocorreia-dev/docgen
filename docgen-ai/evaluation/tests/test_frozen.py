"""The list of the cases is closed before the first real model (plan, section 5.3)."""

import dataclasses
import shutil
from collections import Counter
from collections.abc import Mapping
from pathlib import Path

import pytest
from docgen_eval.case import CASES as FOLDER
from docgen_eval.case import TASKS, Case, load_all
from docgen_eval.frozen import RESERVED, Frozen, FrozenError, draw, summary
from docgen_eval.steps import StepCase, load_steps

CASES = load_all()
HASHES = {"planner-one": "1" * 64, "memory-two": "2" * 64}
MATERIAL = load_steps(CASES)["documenter-py-timeout"]
"""A step of a repository that is only for steps, so no draw keeps it."""


def steps_of(hashes: Mapping[str, str]) -> dict[str, StepCase]:
    return {name: dataclasses.replace(MATERIAL, sha256=one) for name, one in hashes.items()}


STEPS = steps_of(HASHES)


@pytest.fixture
def frozen() -> Frozen:
    return Frozen("a seed", draw(CASES.values(), "a seed"), HASHES)


def test_the_draw_keeps_the_cases_that_the_plan_says(frozen: Frozen) -> None:
    assert Counter(CASES[name].group for name in frozen.reserved) == RESERVED
    assert len(frozen.development) == 8
    assert {*frozen.reserved, *frozen.development} == set(CASES)
    assert frozen.problems(CASES, STEPS) == []


def test_anybody_can_repeat_the_draw() -> None:
    names = [draw(cases, "a seed") for cases in (CASES.values(), reversed(CASES.values()))]
    assert names[0] == names[1]
    assert list(names[0]) == list(names[1])
    # With no seed it depends on the cases alone, and other seeds keep other ones.
    assert draw(CASES.values()) == draw(CASES.values())
    kept = {Frozen("", draw(CASES.values(), str(n)), {}).reserved for n in range(20)}
    assert len(kept) > 5


def changed(case: Case, folder: Path, file: str) -> Case:
    shutil.copytree(TASKS / case.id, folder / case.id)
    with (folder / case.id / file).open("a", encoding="utf-8") as written:
        written.write("\n")
    return Case.load(folder / case.id)


def test_what_changed_after_the_list_was_closed_does_not_run(
    frozen: Frozen, tmp_path: Path
) -> None:
    name = "py-validation"
    another = changed(CASES[name], tmp_path, "repository/README.md")
    assert frozen.problems({**CASES, name: another}, STEPS) == [
        f"{name}: not the case that was closed"
    ]
    assert frozen.problems({**CASES, "of-somebody-else": another}, STEPS) == [
        "of-somebody-else: not on the list",
    ]
    without = {other: case for other, case in CASES.items() if other != name}
    assert frozen.problems(without, STEPS) == [f"{name}: it is on the list and is not here"]
    moved = dataclasses.replace(CASES[name], group="C")
    assert frozen.problems({**CASES, name: moved}, STEPS)

    for steps in ({**HASHES, "memory-two": "3" * 64}, {"planner-one": "1" * 64}):
        assert frozen.problems(CASES, steps_of(steps)) == [
            "memory-two: not the step that was closed"
        ]
    assert frozen.problems(CASES, steps_of({**HASHES, "new": "4" * 64}))


def test_the_list_is_good_in_the_checkout_of_another_machine(tmp_path: Path) -> None:
    """Git only keeps whether a file runs. The other permissions come from the umask."""
    closed = Frozen.load()
    for number, (of_folders, of_files) in enumerate(((0o775, 0o664), (0o700, 0o600))):
        copy = shutil.copytree(FOLDER, tmp_path / str(number))
        for path in copy.rglob("*"):
            path.chmod(of_folders if path.is_dir() else of_files)
        cases = load_all(copy / "tasks")
        steps = load_steps(cases, copy / "steps")
        assert closed.problems(cases, steps) == []
        assert {name: case.asked_sha256 for name, case in cases.items()} == {
            name: case.asked_sha256 for name, case in CASES.items()
        }
    (copy / "tasks/py-validation/repository/README.md").chmod(0o700)
    assert closed.problems(load_all(copy / "tasks"), steps) == [
        "py-validation: not the case that was closed"
    ]


def test_the_checks_of_a_case_may_be_corrected(frozen: Frozen, tmp_path: Path) -> None:
    name = "py-validation"
    case = changed(CASES[name], tmp_path / "checks", "checks.py")
    corrected = frozen.correct(case, "one of the checks was wrong")
    assert corrected.problems({**CASES, name: case}, STEPS) == []
    assert corrected.reserved == frozen.reserved
    [done] = corrected.corrections
    assert (done.before, done.after) == (CASES[name].sha256, case.sha256)

    for wrong, reason in ((case, " "), (CASES[name], "nothing changed")):
        with pytest.raises(FrozenError, match="needs a change and a reason"):
            frozen.correct(wrong, reason)
    another = changed(CASES[name], tmp_path / "request", "repository/README.md")
    with pytest.raises(FrozenError, match="only the checks"):
        frozen.correct(another, "the request was not clear")


def test_the_list_is_read_as_it_was_written(frozen: Frozen, tmp_path: Path) -> None:
    file = tmp_path / "frozen.json"
    frozen.write(file)
    assert Frozen.load(file) == frozen
    assert list(Frozen.load(file).cases) == list(frozen.cases)
    file.write_text(file.read_text().replace('"reserved"', '"kept"', 1))
    with pytest.raises(FrozenError, match="cannot be read"):
        Frozen.load(file)
    with pytest.raises(FrozenError, match="cannot be read"):
        Frozen.load(tmp_path / "missing.json")


def test_only_the_number_of_the_reserved_cases_is_shown(frozen: Frozen) -> None:
    shown = summary(frozen)
    assert {group: about["reserved"] for group, about in shown.items()} == RESERVED
    assert not any(name in str(shown) for name in frozen.reserved)
    assert all(name in str(shown) for name in frozen.development)
