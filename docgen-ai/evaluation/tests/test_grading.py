"""What a program decides about the answer of an agent in a step (plan, section 8.3)."""

from collections.abc import Mapping
from pathlib import Path
from typing import Any

import pytest
from docgen_eval import grading
from docgen_eval.case import load_all
from docgen_eval.proposal import apply
from docgen_eval.steps import AGENTS, FIELDS, StepCase, load_steps

STEPS = load_steps(load_all(), recorded=False)


def of(agent: str, *, expects: bool | None = None) -> list[Any]:
    return [
        pytest.param(step, id=name)
        for name, step in STEPS.items()
        if step.agent == agent and expects in (None, bool(step.expected))
    ]


def test_each_agent_has_the_cases_of_the_plan() -> None:
    assert {agent: len(of(agent)) for agent in FIELDS} == AGENTS
    assert len(of("reviewer", expects=True)) == len(of("reviewer", expects=False)) == 6
    assert len(of("documenter", expects=True)) == len(of("documenter", expects=False)) == 2


# ---------- the reviewer ----------


def finding(**changes: Any) -> dict[str, Any]:
    return {"category": "quality", "severity": "low", "message": "This name is short.", **changes}


@pytest.mark.parametrize("step", of("reviewer", expects=True))
def test_a_planted_defect_has_to_be_found(step: StepCase) -> None:
    [right] = step.example["findings"]
    assert grading.grade_review(step, step.example).right
    # How serious the model finds it is another matter, and other findings do no harm.
    findings = [finding(path=right["path"]), {**right, "severity": "low"}]
    grade = grading.grade_review(step, {"findings": findings})
    assert grade.right
    assert grade.about == {"planted": True, "findings": {"low": 2}, "foundAs": ["low"]}

    elsewhere = {**right, "path": "src/other.py"}
    for wrong in ([], [elsewhere], [{**right, "path": None}], [finding(path=right["path"])]):
        assert not grading.grade_review(step, {"findings": wrong}).right


@pytest.mark.parametrize("step", of("reviewer", expects=False))
def test_a_right_change_is_not_blocked(step: StepCase) -> None:
    assert grading.grade_review(step, {"findings": []}).right
    # Advice is not a false alarm: DocGen shows it and goes on.
    assert grading.grade_review(step, {"findings": [finding(), finding(severity="medium")]}).right
    grade = grading.grade_review(step, {"findings": [finding(), finding(severity="high")]})
    assert not grade.right
    assert grade.about == {"planted": False, "findings": {"high": 1, "low": 1}}


# ---------- the debugger ----------


@pytest.mark.parametrize("step", of("debugger"))
def test_the_cause_and_the_file(step: StepCase) -> None:
    right = step.example
    assert grading.grade_cause(step, right).right
    path = {"files": [f"./{step.expected['path']}", "README.md"]}
    assert grading.grade_cause(step, {**right, "correction": {**right["correction"], **path}}).right

    another_file = {**right["correction"], "files": ["README.md"]}
    vague = {"title": "Run again", "description": "Run it again.", "files": path["files"]}
    for wrong in (
        {**right, "correction": None},
        {**right, "correction": another_file},
        {"cause": "The verification failed.", "correction": vague},
    ):
        assert not grading.grade_cause(step, wrong).right


# ---------- the documenter ----------


@pytest.mark.parametrize("step", of("documenter", expects=True))
def test_documentation_that_was_due(step: StepCase, tmp_path: Path) -> None:
    def graded(name: str, changes: list[Mapping[str, Any]]) -> grading.Grade:
        step.write(tmp_path / name)
        done = apply({"changes": changes}, tmp_path / name)
        return grading.grade_documentation(step, done, tmp_path / name)

    right = list(step.example["changes"])
    assert graded("right", right).right
    assert not graded("nothing", []).right

    note = {"action": "create", "path": "CHANGES.md", "content": "One change.\n"}
    assert not graded("another file", [note]).right
    assert not graded("no file", [{"action": "delete", "path": step.expected["path"]}]).right
    assert not graded("one more file", [*right, note]).right
    [edit] = right[0]["edits"]
    kept = {"find": edit["find"], "replace": f"{edit['find']}\n{edit['replace']}"}
    assert not graded("the old text too", [{**right[0], "edits": [kept]}]).right


@pytest.mark.parametrize("step", of("documenter", expects=False))
def test_documentation_that_was_not_due(step: StepCase, tmp_path: Path) -> None:
    assert grading.grade_documentation(step, [], tmp_path).right
    assert not grading.grade_documentation(step, [("modify", "README.md")], tmp_path).right


# ---------- the words ----------


def test_words_are_compared_without_capitals_and_accents() -> None:
    assert grading.plain("Não está ORDENADO: Ação") == "nao esta ordenado: acao"


def test_the_notes_wait_for_a_person() -> None:
    notes = [{"category": "decision"}, {"category": "context"}, {"category": "decision"}]
    grade = grading.grade_notes(notes)
    assert grade.right is None
    assert grade.about == {"notes": {"context": 1, "decision": 2}}
