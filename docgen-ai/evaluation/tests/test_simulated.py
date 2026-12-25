"""The models that know a part of the cases (plan, section 11.2, F0)."""

import json
from collections.abc import Mapping
from typing import Any

import pytest
from docgen_eval.answers import OUTCOMES
from docgen_eval.calls import AGENT_SCHEMAS
from docgen_eval.case import load_all
from docgen_eval.simulated import (
    MODELS,
    NOT_THERE,
    OTHERS,
    PREFIX,
    Models,
    Solver,
    solves,
)
from docgen_eval.steps import AGENTS, load_steps

CASES = load_all()
STEPS = load_steps(CASES)
SIMULATED = Models(CASES.values(), STEPS.values())
SCHEMAS = {(agent, last): title for title, (agent, last) in AGENT_SCHEMAS.items()}


def asked(agent: str, model: str, text: str, *, last_step: bool = True) -> Any:
    """The answer of a model to an agent that was given this text."""
    request = {
        "model": model,
        "format": {"title": SCHEMAS[agent, last_step]},
        "messages": [{"role": "system", "content": ""}, {"role": "user", "content": text}],
    }
    answer = SIMULATED(request)
    assert answer.error is None, answer.error
    return json.loads(answer.text)


def shown(body: Mapping[str, Any]) -> str:
    """The request of a step as a model would read it, near enough for a simulated one."""
    blocks = [
        f'<data title="{item["title"]}">\n{item["content"]}\n</data>' for item in body["context"]
    ]
    step = json.dumps(body.get("step"), ensure_ascii=False)
    return "\n".join((str(body.get("request", "")), step, *blocks))


def test_who_gets_which_case_right_depends_only_on_the_names() -> None:
    right = {
        percent: sum(solves(f"{PREFIX}{percent}", case) for case in CASES)
        for percent in (0, 40, 80, 100)
    }
    assert (right[0], right[100]) == (0, len(CASES))
    assert 0 < right[40] < right[80] < len(CASES)


@pytest.mark.parametrize("name", STEPS)
def test_each_step_has_its_right_and_its_wrong_answer(name: str) -> None:
    step = STEPS[name]
    text = shown(step.request())
    knows, mistakes = (asked(step.agent, f"{PREFIX}{share}", text) for share in (100, 0))
    assert asked(step.agent, f"{PREFIX}0", text) == mistakes
    if step.agent == "memory":
        assert knows == mistakes == dict(step.example)
        return
    assert knows != mistakes
    assert OUTCOMES[step.agent] in knows
    if step.agent == "planner":
        [planned] = mistakes["plan"]["steps"]
        assert NOT_THERE in planned["files"]
    elif step.agent != "executor":
        nothing = OTHERS[step.agent]
        # What is wrong is to say nothing where there was something to say, and the opposite.
        assert (knows == nothing, mistakes == nothing) == (not step.expected, bool(step.expected))


def test_a_file_is_asked_for_only_until_it_was_seen() -> None:
    case = CASES["java-bug"]
    [wanted] = Solver(case).reads
    request = case.request
    first = asked("planner", f"{PREFIX}100", request, last_step=False)
    assert first == {"tool_calls": [{"tool": "read_file", "argument": wanted}]}
    seen = f"{request}\ntitle=\"read_file '{wanted}'\""
    assert "plan" in asked("planner", f"{PREFIX}100", seen, last_step=False)
    # In the last step there is no other chance to read.
    assert "plan" in asked("planner", f"{PREFIX}100", request)


def test_the_correction_of_a_diagnosis_is_known() -> None:
    debuggers = [step for step in STEPS.values() if step.agent == "debugger"]
    assert len(debuggers) == AGENTS["debugger"]
    for step in debuggers:
        body = step.request("correction")
        body["step"] = {**body["step"], "title": step.example["correction"]["title"]}
        [change] = asked("executor", f"{PREFIX}100", shown(body))["change_set"]["changes"]
        assert change["path"] == step.expected["path"]


def test_a_request_of_no_case_has_no_answer() -> None:
    message = {"role": "user", "content": "Something that nobody wrote a case for."}
    request = {"model": MODELS[0].name, "messages": [message, message]}
    assert SIMULATED(request).text
    title = SCHEMAS["planner", True]
    assert SIMULATED({**request, "format": {"title": title}}).error
