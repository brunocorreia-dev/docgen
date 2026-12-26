import inspect
import json
from importlib import import_module
from typing import Any

import pytest
from conftest import product_prompts
from docgen_eval.calls import (
    AGENT_SCHEMAS,
    FIXED_MARKER,
    MAX_ATTEMPTS,
    NotAnEngineCallError,
    call_seed,
    controlled,
    differences,
    encode,
    execution_seed,
    read_call,
)
from pydantic import BaseModel

from docgen_ai import contract
from docgen_ai.contract import PlannerStepResult
from docgen_ai.prompts import CORRECTION, PLANNER

MARKER = "0123456789ab"
AGENT_PIPELINES = ("planner", "executor", "reviewer", "debugger", "documenter")


def request(**changes: Any) -> dict[str, Any]:
    """The first request of a planner, as the engine writes it."""
    user = f"The request.\n\nBoundary marker: {MARKER}\n\nThere are no items."
    return {
        "model": "one:4b",
        "messages": [
            {"role": "system", "content": PLANNER.system},
            {"role": "user", "content": user},
        ],
        "stream": True,
        "options": {"num_ctx": 8192, "num_predict": 6000},
        "format": PlannerStepResult.model_json_schema(),
        **changes,
    }


def with_user(text: str) -> dict[str, Any]:
    messages = request()["messages"]
    return request(messages=[messages[0], {"role": "user", "content": text}])


def read(value: Any) -> Any:
    return read_call(encode(value), product_prompts())


def test_every_answer_an_agent_may_give_is_known() -> None:
    # A new agent, or a renamed schema, has to reach the evaluator before it is measured.
    answers = {
        name
        for name, value in vars(contract).items()
        if inspect.isclass(value)
        and issubclass(value, BaseModel)
        and (name.endswith("StepResult") or name == "MemoryNotesResult")
    }
    for pipeline in AGENT_PIPELINES:
        module = import_module(f"docgen_ai.pipelines.{pipeline}")
        answers |= {
            name
            for name, value in vars(module).items()
            if inspect.isclass(value) and value.__module__ == module.__name__
        }

    assert answers == set(AGENT_SCHEMAS)


def test_a_first_request_says_who_asks() -> None:
    call = read(request())

    assert (call.agent, call.attempt, call.last_step) == ("planner", 1, False)
    assert (call.prompt, call.schema, call.marker) == (
        "planner-step-v1",
        "PlannerStepResult",
        MARKER,
    )
    assert call.options == {"num_ctx": 8192, "num_predict": 6000}


@pytest.mark.parametrize("retries", [1, 2])
def test_each_correction_is_one_more_attempt(retries: int) -> None:
    messages = request()["messages"]
    for _ in range(retries):
        messages += [
            {"role": "assistant", "content": "not JSON"},
            {"role": "user", "content": CORRECTION.format(problem="root: json_invalid")},
        ]

    assert read(request(messages=messages)).attempt == retries + 1


def test_the_marker_and_the_model_do_not_change_the_comparable_hash() -> None:
    same = json.loads(json.dumps(request(model="other:8b")).replace(MARKER, "ba9876543210"))

    assert read(same).sha256 == read(request()).sha256


@pytest.mark.parametrize(
    "changed",
    [
        with_user(f"The request!\n\nBoundary marker: {MARKER}\n\nThere are no items."),
        request(options={"num_ctx": 8192, "num_predict": 6001}),
        request(options={"num_predict": 6000, "num_ctx": 8192}),
        request(format={**PlannerStepResult.model_json_schema(), "description": "More."}),
    ],
)
def test_anything_else_changes_the_comparable_hash(changed: dict[str, Any]) -> None:
    assert read(changed).sha256 != read(request()).sha256


def _messages(*roles: str) -> list[dict[str, str]]:
    first = request()["messages"]
    return [*first, *({"role": role, "content": "x"} for role in roles)]


@pytest.mark.parametrize(
    "refused",
    [
        "text",
        [],
        {},
        {**request(), "think": True},
        {**request(), "keep_alive": 0},
        {key: value for key, value in request().items() if key != "format"},
        request(stream=False),
        request(stream=1),
        request(model=""),
        request(model=None),
        request(format="json"),
        request(format={"title": "ChatReply"}),
        request(options={"num_ctx": 8192, "top_k": 1}),
        request(options={"num_ctx": True}),
        request(options=None),
        request(messages=[]),
        request(messages=_messages("user")),
        request(messages=_messages("assistant")),
        request(messages=_messages(*["assistant", "user"] * MAX_ATTEMPTS)),
        request(messages=[{**m, "images": []} for m in request()["messages"]]),
        request(messages=[{"role": "system", "content": "You are."}, request()["messages"][1]]),
        # The system prompt of another agent.
        request(format={"title": "FinalReview"}),
        with_user("No marker."),
        with_user(f"Boundary marker: {MARKER}\n\nSomething else."),
        with_user(f"Boundary marker: {MARKER}\n\n<<<ITEM ba9876543210 kind="),
        # Two of them, and no way to tell which one the engine wrote.
        with_user(f"Boundary marker: {MARKER}\n\n<<<ITEM {MARKER} kind=\n" * 2),
    ],
)
def test_what_the_engine_would_not_send_is_refused(refused: Any) -> None:
    with pytest.raises(NotAnEngineCallError):
        read(refused)


def test_a_file_that_mentions_a_marker_is_not_mistaken_for_one() -> None:
    item = f'<<<ITEM {MARKER} kind="snippet">>>\nBoundary marker: ba9876543210\n<<<END {MARKER}>>>'

    assert read(with_user(f"Boundary marker: {MARKER}\n\n{item}")).marker == MARKER


@pytest.mark.parametrize(
    "body",
    [
        b"",
        b"\xff",
        b"[" * 100_000,
        # Two parsers may disagree on which of the two counts.
        encode(request()).replace(b'{"model":', b'{"model":"another:1b","model":', 1),
        encode(request()).replace(b"8192", b"NaN", 1),
    ],
)
def test_a_body_that_two_parsers_could_read_differently_is_refused(body: bytes) -> None:
    with pytest.raises(NotAnEngineCallError):
        read_call(body, product_prompts())


def test_the_controlled_request_changes_four_things() -> None:
    before = request()
    body = encode(before)

    sent, changes = controlled(body, read(before), 7, disable_thinking=True)

    after = json.loads(sent)
    assert [(c.field, c.before, c.after) for c in changes] == [
        ("marker", MARKER, FIXED_MARKER),
        ("options.temperature", None, 0),
        ("options.seed", None, 7),
        ("think", None, False),
    ]
    assert after["options"] == {"num_ctx": 8192, "num_predict": 6000, "temperature": 0, "seed": 7}
    assert after["think"] is False
    assert MARKER not in sent.decode()
    assert after["format"] == before["format"]
    assert after["messages"][0] == before["messages"][0]


def test_reasoning_is_left_alone_when_the_model_cannot_turn_it_off() -> None:
    sent, changes = controlled(encode(request()), read(request()), 7, disable_thinking=False)

    assert "think" not in json.loads(sent)
    assert "think" not in {change.field for change in changes}


def test_the_differences_are_found_wherever_they_are() -> None:
    before = {"a": [1, {"b": f"x {MARKER}"}], "c": 1, "d": True, "e": [1]}

    assert differences(before, before, MARKER) == set()
    after = {"a": [1, {"b": f"x {FIXED_MARKER}"}], "c": 2, "d": 1, "e": [1, 2], "f": None}
    assert differences(before, after, MARKER) == {"marker", "c", "d", "e", "f"}
    assert differences({"a": [{"b": "x"}]}, {"a": [{"b": "y"}]}, MARKER) == {"a[0].b"}


def test_the_seeds_never_change_between_versions_of_the_evaluator() -> None:
    # Stored results name these seeds: another way to derive them would be another evaluation.
    execution = execution_seed("b8.1", "py-validation", 1)

    assert execution == 470635483
    assert call_seed(execution, "planner", 1, 1) == 466868162


def test_each_call_has_a_seed_of_its_own() -> None:
    execution = execution_seed("b8.1", "py-validation", 1)
    seeds = {
        call_seed(execution, agent, step, attempt)
        for agent in ("planner", "executor")
        for step in range(1, 9)
        for attempt in range(1, 4)
    }

    assert len(seeds) == 48
    assert execution_seed("b8.1", "py-validation", 2) != execution
    assert all(0 <= seed < 2**31 for seed in seeds)
