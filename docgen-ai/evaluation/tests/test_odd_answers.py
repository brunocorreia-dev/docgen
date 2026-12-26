"""Whatever a model answers gets a grade. An error of the evaluator would make the execution
invalid, and that stops the whole evaluation (plan, section 11.3)."""

import copy
import json
import random
from pathlib import Path
from typing import Any

import pytest
from docgen_eval.answers import OUTCOMES, Step, accepted, summary
from docgen_eval.case import Case, load_all
from docgen_eval.judge import Judgement
from docgen_eval.manifest import scan
from docgen_eval.relay import CallRecord
from docgen_eval.simulated import OTHERS, Solver, change_set
from docgen_eval.step_trial import StepTrial, _correction
from docgen_eval.steps import StepCase, load_steps
from pydantic import BaseModel

from docgen_ai import contract

STEPS = load_steps(load_all())
RESULTS: dict[str, type[BaseModel]] = {
    "planner": contract.PlannerStepResult,
    "executor": contract.ExecutorStepResult,
    "reviewer": contract.ReviewerStepResult,
    "debugger": contract.DebuggerStepResult,
    "documenter": contract.DocumenterStepResult,
    "memory": contract.MemoryNotesResult,
}
SCHEMAS = {agent: json.loads(json.dumps(r.model_json_schema())) for agent, r in RESULTS.items()}
WORDS = [
    *("", " ", ".", "..", "/", "../x", "/etc/passwd", "C:\\x", "src\\new.py", "src/..", "-rf"),
    *("README.md", "readme.md", "README.md/x", "README.md ", "src", "tests", ".git/config", "nul"),
    *("a\0b", "a\nb", "a:b", "\r", "\u202e", "\N{GRINNING FACE}", "\ud83d", "%s", "{0}", "(" * 99),
    *("a" * 256, "\N{LATIN SMALL LETTER E WITH ACUTE}" * 128, "a/" * 150 + "b", "x" * 5000),
]
CALLS = (CallRecord(number=1, route="POST /api/chat", started_at="", ended="complete"),)


def right(step: StepCase) -> dict[str, Any]:
    if step.agent == "planner":
        return {"plan": Solver(step.case).plan()}
    if step.agent == "executor":
        return {"change_set": change_set(step.case, "reference")}
    if step.agent == "memory":
        return dict(step.example)
    return {OUTCOMES[step.agent]: step.example} if step.example else dict(OTHERS[step.agent])


def odd(answer: dict[str, Any], chance: random.Random) -> dict[str, Any]:
    """The same answer with a part of it lost, repeated or replaced by something strange."""
    answer = copy.deepcopy(answer)
    places: list[tuple[Any, Any]] = []

    def visit(node: Any) -> None:
        for key, inner in list(node.items() if isinstance(node, dict) else enumerate(node)):
            places.append((node, key))
            if isinstance(inner, dict | list):
                visit(inner)

    visit(answer)
    changes = [node[key] for node, key in places if key == "changes"]
    if changes and chance.random() < 0.3:
        action = chance.choice([{"action": "delete"}, {"action": "create", "content": "x"}])
        changes[0].append({**action, "path": chance.choice(WORDS)})
    elif places:
        node, key = chance.choice(places)
        if isinstance(node[key], str):
            node[key] = chance.choice(WORDS)
        elif isinstance(node, list) and chance.random() < 0.5:
            node.append(copy.deepcopy(node[key]))
        else:
            del node[key]
    return answer


class NoJudge:
    """In the place of the judge, which reads what the agent left and has tests of its own."""

    def judge(self, case: Case, tree: Path, _: str, __: Path) -> Judgement:
        assert scan(tree)
        return Judgement(case.sha256, {}, {}, 0.0)


@pytest.mark.parametrize("name", STEPS)
def test_every_answer_that_the_engine_takes_gets_a_grade(name: str, tmp_path: Path) -> None:
    step, chance = STEPS[name], random.Random(name)  # noqa: S311 - the same ones every time
    nobody: Any = None
    trial = StepTrial(STEPS, {}, nobody, NoJudge(), nobody)  # type: ignore[arg-type]
    before, graded = scan(step.case.folder / "repository"), 0
    for number in range(20):
        answer = right(step)
        for _ in range(number % 4):
            answer = odd(answer, chance)
        taken = accepted(SCHEMAS[step.agent], json.dumps(answer))
        if taken is None:
            continue
        found = [Step(step.agent, 1, CALLS, "request", taken)]
        if step.agent == "debugger":
            _correction(step, {"payload": taken})
            then = {"change_set": odd(change_set(step.case, "wrong"), chance)}
            found.append(
                Step("executor", 1, CALLS, "", accepted(SCHEMAS["executor"], json.dumps(then)))
            )
        (folder := tmp_path / str(number)).mkdir()
        grade = trial._grade(step, found, folder)
        json.dumps([grade.verdict(), summary(step.case, before, found)])
        graded += 1
    assert graded >= 5
