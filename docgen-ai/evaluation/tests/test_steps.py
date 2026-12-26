"""The cases of one step of one agent (plan, sections 4 and 5.1)."""

import json
import re
import shutil
from collections import Counter
from pathlib import Path

import pytest
from docgen_eval.case import CASES as FOLDER
from docgen_eval.case import TASKS, Case, CaseError, load_all
from docgen_eval.manifest import differences, scan
from docgen_eval.steps import AGENTS, STANDS_FOR, STEPS, StepCase, load_steps

CASES = load_all()
ALL = load_steps(CASES)


def test_each_agent_has_the_cases_that_the_plan_says() -> None:
    assert Counter(step.agent for step in ALL.values()) == AGENTS
    assert sum(AGENTS.values()) == 42
    reviewed = Counter(bool(step.expected) for step in ALL.values() if step.agent == "reviewer")
    documented = Counter(bool(s.expected) for s in ALL.values() if s.agent == "documenter")
    # Defects to find and nothing to find, a change to make and nothing to change.
    assert (reviewed[True], reviewed[False]) == (6, 6)
    assert (documented[True], documented[False]) == (2, 2)


@pytest.mark.parametrize("name", ALL)
def test_a_recorded_request_has_nothing_of_who_recorded_it(name: str) -> None:
    step = ALL[name]
    for file in step.folder.glob("*.json"):
        text = file.read_text(encoding="utf-8")
        assert not {"operation_id", "model"} & json.loads(text).keys()
        assert not re.search(r"/(home|root|tmp|var)/", text)
        assert not re.search(r"[0-9a-f]{8}-[0-9a-f]{4}-|[0-9a-f]{40}", text)
        assert not [secret for secret in step.case.secrets.values() if secret in text]


def test_the_correction_is_asked_with_the_words_of_the_model() -> None:
    for step in ALL.values():
        if step.agent == "debugger":
            asked = json.dumps(step.request("correction"))
            assert [asked.count(words) for words in STANDS_FOR.values()] == [1, 1]


def test_an_agent_is_asked_about_what_was_there(tmp_path: Path) -> None:
    step = ALL["reviewer-java-bug-defect"]
    assert step.applied == "wrong"
    (tmp_path / "before").mkdir()
    step.case.write_repository(tmp_path / "before")
    step.write(tmp_path / "wrong")
    changed = {
        change.path
        for change in differences(scan(tmp_path / "before"), scan(tmp_path / "wrong"))
        if not change.path.startswith(".git/")
    }
    assert changed == {step.expected["path"]}


def changed_by(folder: Path, file: str) -> set[str]:
    """The steps that are other ones after a file of a case changed."""
    copy = shutil.copytree(TASKS / "java-bug", folder / "java-bug")
    with (copy / file).open("a", encoding="utf-8") as written:
        written.write("\n")
    steps = load_steps({**CASES, "java-bug": Case.load(copy)})
    return {name for name, step in steps.items() if step.sha256 != ALL[name].sha256}


def test_a_check_that_is_corrected_does_not_change_the_steps(tmp_path: Path) -> None:
    """The list of the cases would refuse every step of the case (plan, sections 5.3 and 10.3)."""
    assert changed_by(tmp_path / "checks", "Checks.java") == set()
    of_the_case = {name for name, step in ALL.items() if step.case.id == "java-bug"}
    assert changed_by(tmp_path / "repository", "repository/README.md") == of_the_case
    # A solution counts only where the agent was asked with it there.
    with_it = {name for name in of_the_case if ALL[name].applied == "wrong"}
    tariff = "wrong/src/main/java/parking/Tariff.java"
    assert changed_by(tmp_path / "wrong", tariff) == with_it != set()


@pytest.mark.parametrize(
    ("old", "new", "problem"),
    [
        ('case = "java-bug"', 'case = "java-bug"\nsurprise = 1', "unknown field surprise"),
        ("[expected]", '[expected]\ncause = "x"', "unknown field cause"),
        ('applied = "wrong"', 'applied = "broken"', "there is no broken folder"),
        ('case = "java-bug"', 'case = "java-bag"', "java-bag"),
    ],
)
def test_a_step_that_says_something_else_is_refused(
    tmp_path: Path, old: str, new: str, problem: str
) -> None:
    copy = shutil.copytree(STEPS / "reviewer-java-bug-defect", tmp_path / "step")
    text = (copy / "step.toml").read_text(encoding="utf-8")
    assert old in text
    (copy / "step.toml").write_text(text.replace(old, new, 1), encoding="utf-8")
    with pytest.raises(CaseError, match=problem):
        StepCase.load(copy, CASES)


def test_a_step_without_its_request_is_refused(tmp_path: Path) -> None:
    copy = shutil.copytree(STEPS / "debugger-js-large", tmp_path / "step")
    (copy / "correction.json").unlink()
    with pytest.raises(CaseError, match=r"no correction\.json"):
        StepCase.load(copy, CASES)
    assert StepCase.load(copy, CASES, recorded=False).agent == "debugger"


@pytest.mark.parametrize(
    ("name", "file"),
    [("planner-java-bug", "request"), ("debugger-js-large", "correction")],
)
def test_a_step_is_of_the_case_that_its_request_shows(tmp_path: Path, name: str, file: str) -> None:
    """Who only changes the name in ``step.toml`` does not hide where the request came from."""
    copy = shutil.copytree(STEPS / name, tmp_path / name)
    text = (copy / "step.toml").read_text(encoding="utf-8")
    said = f'case = "{ALL[name].case.id}"'
    assert said in text
    (copy / "step.toml").write_text(text.replace(said, 'case = "py-validation"'), encoding="utf-8")
    if file == "correction":
        body = json.loads((copy / "request.json").read_text(encoding="utf-8"))
        body["request"] = CASES["py-validation"].request
        (copy / "request.json").write_text(json.dumps(body), encoding="utf-8")
    with pytest.raises(CaseError, match=rf"{file}\.json is of another case: record it again"):
        StepCase.load(copy, CASES)
    # To record it again is what is left to do.
    assert StepCase.load(copy, CASES, recorded=False).case.id == "py-validation"


def test_what_is_only_material_is_not_a_task() -> None:
    material = {path.name for path in (FOLDER / "material").iterdir()}
    assert material == {step.case.id for step in ALL.values()} - CASES.keys()
