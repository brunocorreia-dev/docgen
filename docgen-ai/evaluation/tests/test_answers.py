"""The evaluator reads the answers with the rules of the engine (plan, section 8.3)."""

import copy
import json
import random
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any

import pytest
from conftest import ANSWERS, relayed
from docgen_eval.answers import accepted, proposals, steps, summary
from docgen_eval.case import Case
from docgen_eval.fake_ollama import FakeAnswer
from docgen_eval.manifest import Entry
from docgen_eval.relay import RelaySettings
from pydantic import BaseModel, ValidationError

from docgen_ai import contract
from docgen_ai.pipelines import debugger, documenter, executor, planner, reviewer
from docgen_ai.pipelines.generation import _strip_fence

TOOLS = {"tool_calls": [{"tool": "read_file", "argument": "src/a.py"}, {"tool": "list_files"}]}
CHANGES = {
    "change_set": {
        "summary": "Three files.",
        "changes": [
            {"action": "create", "path": "a.py", "content": ""},
            {"action": "modify", "path": "b.py", "edits": [{"find": "a", "replace": ""}]},
            {"action": "delete", "path": "c.py"},
        ],
    }
}
FINDING = {"category": "quality", "severity": "high", "path": "a.py", "message": "Wrong."}
REVIEW = {"review": {"summary": "One.", "findings": [FINDING]}}
SCHEMAS: list[tuple[type[BaseModel], list[Any]]] = [
    (contract.PlannerStepResult, [ANSWERS["planner"], TOOLS]),
    (planner.FinalPlan, [ANSWERS["planner"]]),
    (contract.ExecutorStepResult, [CHANGES, TOOLS]),
    (executor.FinalChangeSet, [CHANGES]),
    (contract.ReviewerStepResult, [REVIEW, TOOLS]),
    (reviewer.FinalReview, [REVIEW]),
    (contract.DebuggerStepResult, [ANSWERS["debugger"], TOOLS]),
    (debugger.FinalDiagnosis, [ANSWERS["debugger"]]),
    (contract.DocumenterStepResult, [CHANGES, TOOLS]),
    (documenter.FinalDocumentation, [CHANGES]),
    (contract.MemoryNotesResult, [ANSWERS["memory"]]),
]
NOTE = '{"notes": [{"category": "context", "title": "Stock", "body": "%s"}]}'
VALUES = [
    None,
    "",
    "x",
    "create",
    "\ud83d",
    "x" * 5000,
    0,
    1.5,
    True,
    [],
    {},
    [None],
    {"x": 1},
    ["x"] * 60,
]


def takes(model: type[BaseModel], text: str) -> bool:
    """What the engine does with the answer."""
    try:
        model.model_validate_json(_strip_fence(text))
    except ValidationError:
        return False
    return True


def changed(value: Any, chance: random.Random) -> Any:
    """The same answer with one part of it lost, repeated or replaced, as a model may do."""
    value = copy.deepcopy(value)
    places: list[tuple[Any, Any]] = []

    def visit(node: Any) -> None:
        items = node.items() if isinstance(node, dict) else enumerate(node)
        for key, inner in list(items):
            places.append((node, key))
            if isinstance(inner, dict | list):
                visit(inner)

    visit(value)
    node, key = chance.choice(places)
    match chance.randrange(4):
        case 0:
            del node[key]
        case 1 if isinstance(node, dict):
            node[f"{key}s"] = node[key]
        case 1:
            node.append(node[key])
        case 2 if isinstance(node, dict):
            node.update(copy.deepcopy(chance.choice([TOOLS, CHANGES, ANSWERS["planner"]])))
        case _:
            node[key] = chance.choice(VALUES)
    return value


@pytest.mark.parametrize(("model", "answers"), SCHEMAS, ids=lambda v: getattr(v, "__name__", ""))
def test_an_answer_is_valid_when_the_engine_takes_it(
    model: type[BaseModel], answers: Sequence[Any]
) -> None:
    schema = json.loads(json.dumps(model.model_json_schema()))
    chance = random.Random(model.__name__)  # noqa: S311 - the same changes every time
    outcomes = set()
    for answer in answers:
        assert accepted(schema, json.dumps(answer)) == answer
        tried = answer
        for number in range(1500):
            # Up to three changes on the same answer.
            tried = changed(answer if number % 3 == 0 else tried, chance)
            text = json.dumps(tried)
            valid = takes(model, text)
            assert (accepted(schema, text) is not None) is valid, text[:2000]
            outcomes.add(valid)
            if not tried:
                tried = answer
    assert outcomes == {True, False}


@pytest.mark.parametrize(
    "text",
    [
        "",
        "null",
        "[]",
        "Here it is: {}",
        '{"notes": []} and more',
        '```json\n{"notes": []}\n```',
        '```\n{"notes": []}\n```',
        '``` {"notes": []}```',
        '```json {"notes": []}```',
        ' \n{"notes": []}\n ',
        '{"notes": [], "notes": []}',
        '{"notes": NaN}',
        '{"notes": ["\\ud800"]}',
        NOTE % "\\ud83d\\ude00",
        NOTE % "\\ud83d",
        NOTE % "\\ude00 and more",
        '{"notes": ["a\nb"]}',
        '{"notes": [],}',
        "[" * 100_000,
    ],
)
def test_what_is_not_quite_json_is_read_as_the_engine_does(text: str) -> None:
    model = contract.MemoryNotesResult
    assert (accepted(model.model_json_schema(), text) is not None) is takes(model, text)


@pytest.mark.parametrize(("name", "valid"), [("read_file", True), ("read_file\\n", False)])
def test_the_name_of_a_tool_ends_where_the_engine_says(name: str, valid: bool) -> None:
    """For Python, a pattern may end before a last newline."""
    model, text = contract.PlannerStepResult, f'{{"tool_calls": [{{"tool": "{name}"}}]}}'
    assert takes(model, text) is valid
    assert (accepted(model.model_json_schema(), text) is not None) is valid


def test_half_of_a_character_is_not_an_answer() -> None:
    schema = contract.MemoryNotesResult.model_json_schema()
    assert accepted(schema, NOTE % "\\ud83d\\ude00")
    assert accepted(schema, NOTE % "\\ud83d") is None


# ---------- the steps, through the real engine ----------


def in_turn(*texts: str) -> Any:
    given = iter(texts)
    return lambda _: FakeAnswer(text=next(given))


def test_a_step_ends_in_the_first_answer_that_is_valid(
    tmp_path: Path, settings: RelaySettings
) -> None:
    plan, tools = json.dumps(ANSWERS["planner"]), json.dumps(TOOLS)
    answers = in_turn(tools, "no", plan, "no", "{}", json.dumps(CHANGES), *["no"] * 3)
    with relayed(tmp_path / "calls", settings, answers) as (engine, relay, _):
        for agent in ("planner", "planner", "executor", "reviewer"):
            engine.ask(agent)
    # The engine has an answer a moment before the relay keeps the call, so this waits for its end.
    found = steps(relay.records, tmp_path / "calls" / "bodies")
    assert [(s.agent, s.number, len(s.calls), s.answer is not None) for s in found] == [
        ("planner", 1, 1, True),
        ("planner", 2, 2, True),
        ("executor", 1, 3, True),
        ("reviewer", 1, 3, False),
    ]
    assert found[0].outcome is None
    assert found[1].outcome == ANSWERS["planner"]["plan"]
    assert all(step.counts and not step.timed_out for step in found)


def test_an_answer_that_never_came_does_not_count(tmp_path: Path, settings: RelaySettings) -> None:
    answers = lambda _: FakeAnswer(text="{}", hang_up_after=0)  # noqa: E731
    with relayed(tmp_path / "calls", settings, answers) as (engine, relay, _):
        engine.ask("planner")
    [step] = steps(relay.records, tmp_path / "calls" / "bodies")
    assert (step.counts, step.answer) == (False, None)


# ---------- what is counted ----------


class Told:
    """A step that these tests write by hand."""

    timed_out = False
    counts = True

    def __init__(self, agent: str, outcome: Any, request: str = "", attempts: int = 1) -> None:
        self.agent, self.outcome, self.request = agent, outcome, request
        self.calls = [None] * attempts
        self.answer = outcome


def notice(what: str, text: str) -> str:
    return f'<<<ITEM m kind="notice" title="Your {what} was refused">>>\n{text}\n<<<END m>>>\n'


def change_set(*changes: tuple[str, str]) -> dict[str, Any]:
    return {"summary": "x", "changes": [{"action": a, "path": p} for a, p in changes]}


START: Mapping[str, Entry] = {
    path: Entry("file", 0o644, "x")
    for path in ("src/estoque.py", "tests/test_estoque.py", ".gitignore")
}


def test_a_refusal_is_of_the_answer_before_it() -> None:
    missing = notice("change set", 'src/a.py: "x" looks for text the file does not have.')
    other = notice("change set", "A reason nobody wrote down here.")
    found: Any = [
        Told("executor", change_set(("modify", "src/a.py"))),
        Told("executor", None, missing),  # it reads a file first, and still has the notice
        Told("executor", change_set(("modify", "./src/a.py")), missing),
        Told("reviewer", {"summary": "x", "findings": []}),
        Told("executor", change_set(("create", "b.py")), missing + other),
        Told("documenter", change_set(), notice("plan", "of somebody else")),
    ]
    assert [(p.agent, p.files, p.refusal) for p in proposals(found)] == [
        ("executor", (("modify", "src/a.py"),), "text not found"),
        ("executor", (("modify", "src/a.py"),), "other"),
        ("executor", (("create", "b.py"),), None),
        ("documenter", (), None),
    ]


def test_the_summary_has_only_counts(validation: Case) -> None:
    plan = {
        "summary": "x",
        "steps": [
            {"title": "x", "description": "x", "files": ["src/estoque.py", "src/nada.py"]},
            {"title": "x", "description": "x", "files": ["./.gitignore"]},
        ],
    }
    read = '<<<ITEM m kind="tool_result" title="read_file \'src/estoque.py\'">>>'
    found: Any = [
        Told("planner", None),
        Told("planner", plan, read, attempts=2),
        Told("executor", change_set(("modify", ".gitignore"), ("modify", "src/estoque.py"))),
        Told("executor", change_set(("modify", "src/estoque.py"))),
    ]
    found[0].counts = found[0].answer = False
    assert summary(validation, START, found) == {
        "agents": {
            "planner": {"steps": 1, "valid": 1, "first": 0, "timedOut": 0},
            "executor": {"steps": 2, "valid": 2, "first": 2, "timedOut": 0},
        },
        "plan": {"needed": 2, "neededCited": 1, "cited": 2, "read": 1, "unknown": 1},
        "changes": {"proposed": 2, "refused": {}, "outside": 1, "outsideRefused": 0},
    }
