"""An execution starts from nothing, and proves it (plan, sections 6.2 and 6.3)."""

from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

import pytest
from conftest import MODEL, OTHER_MODEL, two_models
from docgen_eval.case import Case, load_all
from docgen_eval.execution import Conditions, Stage, first_request_problems
from docgen_eval.frozen import FROZEN, Frozen
from docgen_eval.relay import CallRecord, problems
from docgen_eval.zone import processes_of

pytestmark = pytest.mark.zones

MARK = "azulejo-7391"


@dataclass
class Observed:
    state: dict[str, Any]
    unexpected: list[str]
    first: CallRecord
    records: list[CallRecord]
    requests: str


def note(stage: Stage, category: str, *project: str) -> None:
    """What earlier work leaves behind, worded so that a search for the request finds it."""
    stage.docgen.ask(
        *("memory", "add", "--category", category, *project),
        *("--title", f"Retirar unidades do estoque ({category})"),
        *("--body", f"Ao retirar unidades do estoque, lembre de {MARK}."),
    ).expect()


@pytest.fixture(scope="module")
def executions(
    conditions: Callable[..., Conditions],
    validation: Case,
    tmp_path_factory: pytest.TempPathFactory,
) -> list[Observed]:
    """Two clean ones, with another model in the second, one that finds a note, and in the end one
    of a case that is reserved.

    Each leaves a report and a convention behind before it ends.
    """
    observed = []
    reserved = load_all()[Frozen.load(FROZEN).reserved[0]]
    runs = (
        *((validation, MODEL, False), (validation, OTHER_MODEL, False)),
        *((validation, MODEL, True), (reserved, MODEL, False)),
    )
    with two_models() as ollama:
        for case, model, planted in runs:
            folder = tmp_path_factory.mktemp("execution")
            with Stage(case, conditions(ollama, model), folder) as stage:
                state = stage.set_up()
                unexpected = stage.unexpected(state)
                if planted:
                    assert unexpected == []
                    note(stage, "CONVENTION")
                    unexpected = stage.unexpected(stage.read_state())
                assert stage.plan(timeout=90).expect()["state"] == "WAITING_APPROVAL"
                first = stage.first_request()
                assert first is not None
                if not planted:
                    note(stage, "CONVENTION")
                    note(stage, "SESSION", "--project", case.project)
            assert processes_of(stage.conditions.uid) == []
            bodies = sorted((folder / "calls" / "bodies").glob("*.request.json"))
            text = "".join(body.read_text(encoding="utf-8") for body in bodies)
            observed.append(Observed(state, unexpected, first, stage.relay.records, text))
    return observed


def test_every_execution_starts_from_the_same_state(executions: list[Observed]) -> None:
    assert [execution.state for execution in executions[1:3]] == [executions[0].state] * 2
    assert executions[0].unexpected == executions[1].unexpected == []


def test_the_first_request_does_not_depend_on_what_ran_before(executions: list[Observed]) -> None:
    first, second, *_ = executions
    assert first.first.comparable_sha256
    assert first_request_problems(second.first, first.first.comparable_sha256) == []
    # The name of the model is the only difference that is expected.
    assert first.first.request_in_sha256 != second.first.request_in_sha256


def test_nothing_of_an_execution_reaches_the_next(executions: list[Observed]) -> None:
    assert MARK not in executions[0].requests + executions[1].requests


def test_a_reserved_case_gets_nothing_from_the_others(executions: list[Observed]) -> None:
    reserved = executions[3]
    assert reserved.unexpected == []
    assert first_request_problems(reserved.first, None) == []
    assert MARK not in reserved.requests


def test_a_note_from_before_is_noticed_twice(executions: list[Observed]) -> None:
    """The control of the tests above: with state left over, both checks have to complain."""
    planted = executions[2]
    assert planted.unexpected == ["initial state: listedNotes", "initial state: notes"]
    assert first_request_problems(planted.first, executions[0].first.comparable_sha256) == [
        "first request: not the one of the earlier executions of this case"
    ]
    assert MARK in planted.requests


def test_the_relay_sees_a_valid_conversation(executions: list[Observed]) -> None:
    for execution in executions:
        assert problems(execution.records, controls=False) == []
        assert execution.first.agent == "planner"
        assert execution.first.prompt is not None
