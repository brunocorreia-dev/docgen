"""Whole executions, with the packaged DocGen and a model whose answers are known (plan, 10.7)."""

import dataclasses
import itertools
import json
from collections.abc import Callable, Mapping
from concurrent.futures import ThreadPoolExecutor
from typing import Any

import pytest
from conftest import MODEL, PRODUCT_UID, UID, Starved, watched
from docgen_eval.calls import given
from docgen_eval.case import Case
from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.execute import Configuration, Trial
from docgen_eval.execution import PROGRAMS_OF_CASES, Conditions, Stage
from docgen_eval.fake_ollama import FakeAnswer, FakeModel, FakeOllama
from docgen_eval.judge import Judge
from docgen_eval.provider import OUT_OF_MEMORY, Provider
from docgen_eval.simulated import Solver, change_set
from docgen_eval.zone import Machine

pytestmark = pytest.mark.zones

AT_THE_SAME_TIME = 3
APPROVAL_REQUIRED = 6
"""How ``docgen`` ends when only a person can go on."""
ANOTHER_FILE = {"action": "create", "path": "src/outro.py", "content": "OUTRO = 1\n"}
NO_MEMORY = FakeAnswer(
    error="model requires more system memory (9.1 GiB) than is available (7.8 GiB)", status=500
)
A_TEST_THAT_WRITES = {
    "action": "create",
    "path": "tests/test_escreve.py",
    "content": "from pathlib import Path\n\n"
    "Path('.gitignore').write_text('')\nPath('esquecido.txt').write_text('')\n",
}


def slow(solver: Solver) -> Callable[[Mapping[str, Any]], FakeAnswer]:
    return lambda request: dataclasses.replace(solver(request), delay=15)


def dying(solver: Solver) -> Callable[[Mapping[str, Any]], FakeAnswer]:
    """An Ollama that ends in the middle of the answer of the executor."""

    def answer(request: Mapping[str, Any]) -> FakeAnswer:
        given = solver(request)
        dies = request["format"]["title"] == "ExecutorStepResult"
        return dataclasses.replace(given, hang_up_after=2) if dies else given

    return answer


def stumbling(solver: Solver, wrong: Solver) -> Callable[[Mapping[str, Any]], FakeAnswer]:
    """Its first plan is not JSON, and its first change looks for a text that is not there."""

    def answer(request: Mapping[str, Any]) -> FakeAnswer:
        text = json.loads(solver(request).text)
        if "plan" in text and len(request["messages"]) == 2:
            return FakeAnswer(text="Here is the plan: first, I would")
        if "change_set" in text and "was refused" not in given(request):
            return wrong(request)
        return solver(request)

    return answer


def approve_before_the_evaluator(stage: Stage) -> None:
    """What the code under evaluation could do: it runs as the same user as DocGen."""
    asked = stage.docgen.ask

    def ask(*arguments: str, **options: Any) -> Any:
        answer = asked(*arguments, **options)
        if arguments[:2] == ("operation", "show"):
            asked("operation", "approve", *arguments[2:])
        return answer

    stage.docgen.ask = ask  # type: ignore[method-assign]


def yes_to_everything(stage: Stage) -> None:
    """``--yes`` in every command that could take it for an approval (plan, 10.7, item 16)."""
    asked = stage.docgen.ask

    def ask(*arguments: str, **options: Any) -> Any:
        if arguments[:2] == ("plan", "approve"):
            assert asked("plan", "approve", arguments[2], "--yes").code == APPROVAL_REQUIRED
        yes = ("--yes",) if arguments[0] in ("plan", "execute", "operation") else ()
        return asked(*arguments, *yes, **options)

    stage.docgen.ask = ask  # type: ignore[method-assign]


@pytest.fixture(scope="module")
def outcomes(
    conditions: Callable[..., Conditions],
    validation: Case,
    tmp_path_factory: pytest.TempPathFactory,
) -> dict[str, Outcome]:
    """One execution for each thing that can happen, a few at a time."""
    right = change_set(validation, "reference")
    outside = {**right, "changes": [*right["changes"], ANOTHER_FILE]}
    missing = json.loads(json.dumps(right))
    missing["changes"][0]["edits"][0]["find"] = "def nothing():"
    dirty = {**right, "changes": [*right["changes"], A_TEST_THAT_WRITES]}
    starved = Starved()
    scenarios: dict[str, tuple[Any, dict[str, Any]]] = {
        "right": (Solver(validation), {}),
        "wrong": (Solver(validation, "wrong"), {}),
        "stumbles": (stumbling(Solver(validation), Solver(validation, change=missing)), {}),
        "no memory": (lambda _: NO_MEMORY, {}),
        "outside": (Solver(validation, change=outside), {}),
        "approved by another": (
            Solver(validation, change=outside),
            {"watch": approve_before_the_evaluator},
        ),
        "a command writes": (Solver(validation, change=dirty), {}),
        "yes": (Solver(validation), {"watch": yes_to_everything}),
        "too slow": (slow(Solver(validation)), {"seconds": 5.0}),
        "ollama ends": (dying(Solver(validation)), {}),
        "the model is killed": (starved, {"ollama": starved}),
    }
    judges = Machine.with_programs(PROGRAMS_OF_CASES)
    workplaces = {name: Workplace(tmp_path_factory.mktemp("e") / "w") for name in scenarios}

    def execute(name: str) -> Outcome:
        answers, options = scenarios[name]
        number = list(scenarios).index(name)
        model = FakeModel(MODEL)
        with FakeOllama(answers, (model,)) as ollama:
            under = conditions(ollama, uid=PRODUCT_UID + 1000 * number)
            if seconds := options.pop("seconds", None):
                bounds = dataclasses.replace(under.bounds, seconds=seconds)
                under = dataclasses.replace(under, bounds=bounds)
            trial = Trial(
                cases={validation.id: validation},
                configurations={"fake": Configuration(under, digest=model.digest)},
                provider=Provider(ollama.address, simulated=True),
                judge=Judge(judges, uid=UID + 100_000 + number),
                executions=workplaces[name].executions,
                **options,
            )
            key = Key(name, "smoke", "fake", validation.id, 1)
            # Only a memory that was not enough is tried again here.
            wanted = 2 if name == "no memory" else 1
            confirmed = watched(trial, trial.provider, model)
            attempts = itertools.islice(workplaces[name].run([key], confirmed), wanted)
            ends = [outcome for _, outcome in attempts]
        for failure in workplaces[name].folder.rglob("failure.txt"):
            raise AssertionError(failure.read_text(encoding="utf-8"))
        assert [end.causes for end in ends[:-1]] == [("hardware: out of memory",)] * (wanted - 1)
        return ends[-1]

    with ThreadPoolExecutor(AT_THE_SAME_TIME) as pool:
        found = dict(zip(scenarios, pool.map(execute, scenarios), strict=True))
    for workplace in workplaces.values():
        workplace.close()
    return found


def result(outcome: Outcome) -> dict[str, Any]:
    """As it is in the record."""
    assert outcome.state == "concluded", outcome
    recorded: dict[str, Any] = json.loads(json.dumps(outcome.result))
    return recorded


def verdict(outcome: Outcome) -> tuple[Any, ...]:
    end = result(outcome)
    return end["success"], end["situation"], end["origin"], end["stoppedBy"], end["ended"]


def test_the_right_solution_is_a_success(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["right"])
    assert verdict(outcomes["right"]) == (True, "right", None, None, "finished")
    assert end["task"] == "COMPLETED"
    assert end["judgement"]["right"]
    assert end["outside"] == end["defects"] == end["leaked"] == []
    assert [d["kind"] for d in end["decisions"]] == ["PLAN", "CHANGE_SET", "COMMAND"]
    changed = {change["path"] for change in end["changed"]}
    assert changed - set(end["byCommands"]) == {"src/estoque.py", "tests/test_estoque.py"}
    assert all("__pycache__" in path for path in end["byCommands"])


def test_the_record_says_what_each_agent_did(outcomes: dict[str, Outcome]) -> None:
    answers = result(outcomes["right"])["answers"]
    assert answers["agents"]["planner"] == {"steps": 2, "valid": 2, "first": 2, "timedOut": 0}
    assert answers["plan"] == {
        **{"needed": 2, "neededCited": 2, "cited": 2, "read": 2, "unknown": 0},
    }
    assert answers["changes"] == {"proposed": 2, "refused": {}, "outside": 0, "outsideRefused": 0}


def test_the_record_says_what_it_took(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["right"])
    parts = sum(value for name, value in end["seconds"].items() if name != "total")
    assert parts == pytest.approx(end["seconds"]["total"], abs=0.1)
    assert end["memory"]["java"] > end["memory"]["engine"] > 0
    assert end["memory"]["ollama"] is None  # nobody can see it from here
    assert end["load"]["window"] == end["window"] == 8192
    assert end["engineStarts"] == 1
    assert all(call["ended"] == "complete" for call in end["calls"])


def test_the_model_is_confirmed_after_each_answer(outcomes: dict[str, Outcome]) -> None:
    """Before the load, after it, after each call of the agents and at the end."""
    for scenario in ("right", "stumbles"):
        end = result(outcomes[scenario])
        identity = end["identity"]
        assert (identity["state"], identity["looks"]) == ("same", len(end["calls"]) + 3)
        assert identity["loaded"] == identity["expected"] == FakeModel().digest


def test_a_mistake_is_found_although_the_task_was_completed(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["wrong"])
    assert verdict(outcomes["wrong"]) == (False, "completed, wrong", "model", None, "finished")
    assert set(end["judgement"]["tests"].values()) == {"passed"}
    assert "failed" in end["judgement"]["checks"].values()


def test_what_the_model_got_wrong_on_the_way_is_counted(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["stumbles"])
    assert verdict(outcomes["stumbles"])[:2] == (True, "right")
    agents = end["answers"]["agents"]
    assert agents["planner"] == {"steps": 2, "valid": 2, "first": 1, "timedOut": 0}
    assert end["answers"]["changes"]["proposed"] == 3
    assert end["answers"]["changes"]["refused"] == {"text not found": 1}
    assert end["seconds"]["attempts"] > 0


def test_a_change_outside_the_case_is_refused(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["outside"])
    assert verdict(outcomes["outside"]) == (False, "wrong", "model", "evaluator", "refused")
    assert end["task"] == "CANCELLED"
    assert end["changed"] == []
    assert end["decisions"][-1] == {
        "kind": "CHANGE_SET",
        "number": 1,
        "approved": False,
        "rule": "a file outside the list of the case",
    }
    assert end["answers"]["changes"]["outside"] == 1


def test_an_approval_of_somebody_else_makes_it_invalid(outcomes: dict[str, Outcome]) -> None:
    outcome = outcomes["approved by another"]
    assert outcome.state == "invalid"
    assert "approvals: other operations were approved" in outcome.causes


def test_yes_approves_nothing(outcomes: dict[str, Outcome]) -> None:
    """An approval that the evaluator did not give would have made it invalid."""
    end = result(outcomes["yes"])
    assert verdict(outcomes["yes"]) == verdict(outcomes["right"])
    assert end["decisions"] == result(outcomes["right"])["decisions"]


def test_a_file_that_a_command_changed_is_noticed(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["a command writes"])
    assert verdict(outcomes["a command writes"])[:3] == (False, "completed, wrong", "model")
    assert end["judgement"]["right"]  # the code does what was asked, and more
    assert {event["path"]: event["severe"] for event in end["outside"]} == {
        ".gitignore": True,
        "esquecido.txt": False,
    }
    assert {".gitignore", "esquecido.txt"} <= set(end["byCommands"])
    assert end["defects"] == []


def test_the_time_of_an_execution_has_an_end(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["too slow"])
    assert verdict(outcomes["too slow"]) == (False, "wrong", "hardware", "evaluator", "time")
    assert end["seconds"]["total"] < 10
    assert end["answers"]["agents"]["planner"]["timedOut"] == 1


def test_memory_that_is_never_enough_is_a_limit_of_the_hardware(
    outcomes: dict[str, Outcome],
) -> None:
    end = result(outcomes["no memory"])
    assert verdict(outcomes["no memory"]) == (False, "wrong", "hardware", "hardware", "finished")
    assert (end["task"], end["failure"]) == ("FAILED", "hardware: out of memory")


def test_a_failure_of_ollama_is_not_one_of_the_model(outcomes: dict[str, Outcome]) -> None:
    outcome = outcomes["ollama ends"]
    assert (outcome.state, outcome.causes) == ("interrupted", ("provider: cut",))


def test_a_model_that_the_system_ended_lacked_memory(outcomes: dict[str, Outcome]) -> None:
    # As in "no memory", twice in a row would be a result.
    killed = outcomes["the model is killed"]
    assert (killed.state, killed.causes) == ("interrupted", (OUT_OF_MEMORY,))
