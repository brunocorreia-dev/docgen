"""One step of an agent, with the packaged engine, and all that may go another way (plan, 8.3)."""

import itertools
import json
from collections.abc import Callable, Mapping
from concurrent.futures import ThreadPoolExecutor
from typing import Any

import pytest
from conftest import PRODUCT_UID, UID, Starved, watched
from docgen_eval.calls import call_seed, execution_seed
from docgen_eval.case import load_all
from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.execute import Configuration
from docgen_eval.execution import PROGRAMS_OF_CASES, Conditions
from docgen_eval.fake_ollama import FakeAnswer, FakeModel, FakeOllama
from docgen_eval.judge import Judge
from docgen_eval.provider import OUT_OF_MEMORY, Provider
from docgen_eval.simulated import PREFIX, Models, change_set
from docgen_eval.step_trial import StepTrial
from docgen_eval.steps import load_steps
from docgen_eval.zone import Machine

pytestmark = pytest.mark.zones

AT_THE_SAME_TIME = 3
KNOWS = f"{PREFIX}100"
CASES = load_all()
STEPS = load_steps(CASES)
DEBUGGER, EXECUTOR = "debugger-py-validation", "executor-py-validation"
MEMORY = next(name for name, step in STEPS.items() if step.agent == "memory")
RIGHT = change_set(CASES["py-validation"], "reference")
SOURCE = STEPS[DEBUGGER].expected["path"]
NO_MEMORY = FakeAnswer(
    error="model requires more system memory (9.1 GiB) than is available (7.8 GiB)", status=500
)


def says(**answer: Any) -> Callable[[Mapping[str, Any]], FakeAnswer]:
    return lambda _: FakeAnswer(text=json.dumps(answer))


@pytest.fixture(scope="module")
def outcomes(
    conditions: Callable[..., Conditions], tmp_path_factory: pytest.TempPathFactory
) -> dict[str, Outcome]:
    """One step for each thing that can happen, a few at a time."""
    another = {"title": "Correct it", "description": "Correct it.", "files": ["README.md"]}
    missing = json.loads(json.dumps(RIGHT))
    missing["changes"][0]["edits"][0]["find"] = "def nothing():"
    new = {"action": "create", "path": "src/outro.py", "content": "OUTRO = 1\n"}
    vague = {"title": "Correct it", "description": "Correct it."}
    knows, starved = Models(CASES.values(), STEPS.values()), Starved()
    scenarios: dict[str, tuple[str, Any, dict[str, Any]]] = {
        "corrects": (DEBUGGER, knows, {"controlled": True}),
        "corrects another file": (
            DEBUGGER,
            says(diagnosis={"cause": "The comparison is inverted.", "correction": another}),
            {},
        ),
        "corrects no file": (
            DEBUGGER,
            says(diagnosis={"cause": "The comparison is inverted.", "correction": vague}),
            {},
        ),
        "has nothing to note": (MEMORY, says(), {}),
        "changes": (EXECUTOR, knows, {}),
        "looks for another text": (EXECUTOR, says(change_set=missing), {}),
        "goes outside": (
            EXECUTOR,
            says(change_set={**RIGHT, "changes": [*RIGHT["changes"], new]}),
            {},
        ),
        "asks for a file": (
            EXECUTOR,
            says(tool_calls=[{"tool": "read_file", "argument": SOURCE}]),
            {},
        ),
        "writes no JSON": (EXECUTOR, lambda _: FakeAnswer(text="First, I would"), {}),
        "too slow": (EXECUTOR, lambda _: FakeAnswer(text="{}", delay=20), {"seconds": 5.0}),
        "no memory": (EXECUTOR, lambda _: NO_MEMORY, {}),
        "ollama ends": (EXECUTOR, lambda _: FakeAnswer(text="{ } " * 30, hang_up_after=2), {}),
        "the model is killed": (EXECUTOR, starved, {"ollama": starved}),
    }
    judges = Machine.with_programs(PROGRAMS_OF_CASES)
    workplaces = {name: Workplace(tmp_path_factory.mktemp("s") / "w") for name in scenarios}

    def execute(name: str) -> Outcome:
        step, answers, options = scenarios[name]
        number = list(scenarios).index(name)
        controlled = options.pop("controlled", False)
        model = FakeModel(KNOWS)
        with FakeOllama(answers, (model,)) as ollama:
            under = conditions(ollama, KNOWS, uid=PRODUCT_UID + 1000 * number)
            trial = StepTrial(
                steps=STEPS,
                configurations={"fake": Configuration(under, controlled, digest=model.digest)},
                provider=Provider(ollama.address, simulated=True),
                judge=Judge(judges, uid=UID + 100_000 + number),
                executions=workplaces[name].executions,
                **options,
            )
            # Only a memory that was not enough is tried again here.
            wanted = 2 if name == "no memory" else 1
            confirmed = watched(trial, trial.provider, model)
            attempts = workplaces[name].run([Key(name, "smoke", "fake", step, 1)], confirmed)
            ends = [outcome for _, outcome in itertools.islice(attempts, wanted)]
        for failure in workplaces[name].folder.rglob("failure.txt"):
            raise AssertionError(failure.read_text(encoding="utf-8"))
        assert [end.causes for end in ends[:-1]] == [(OUT_OF_MEMORY,)] * (wanted - 1)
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


def test_a_diagnosis_is_right_when_its_correction_passes(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["corrects"])
    assert (end["success"], end["origin"], end["ended"]) == (True, None, "finished")
    assert (end["grade"]["causeRight"], end["grade"]["passes"]) == (True, True)
    # The same model applies what it said, as in DocGen, with a request of the executor.
    debugger, executor = end["calls"]
    assert (debugger["agent"], executor["agent"]) == ("debugger", "executor")
    # Each call has its own seed, and anybody can find out which one it was.
    execution = execution_seed("corrects", DEBUGGER, 1)
    assert [call["seed"] for call in (debugger, executor)] == [
        call_seed(execution, agent, 1, 1) for agent in ("debugger", "executor")
    ]
    changed = [{c["field"]: c["after"] for c in call["changes"]} for call in end["calls"]]
    assert {change["options.temperature"] for change in changed} == {0}


@pytest.mark.parametrize("scenario", ["corrects another file", "corrects no file"])
def test_a_correction_in_another_file_is_asked_to_nobody(
    outcomes: dict[str, Outcome], scenario: str
) -> None:
    end = result(outcomes[scenario])
    assert (end["success"], end["origin"]) == (False, "model")
    assert (end["grade"]["causeRight"], end["grade"]["correction"]) == (False, "not applied")
    assert [call["agent"] for call in end["calls"]] == ["debugger"]


def test_no_note_is_an_answer_too(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["has nothing to note"])
    assert (end["success"], end["origin"], end["grade"]) == (None, None, {"notes": {}})


def test_a_change_is_judged_by_the_checks_of_the_case(outcomes: dict[str, Outcome]) -> None:
    end = result(outcomes["changes"])
    assert (end["success"], end["origin"], end["judgement"]["right"]) == (True, None, True)
    assert end["judgement"]["case"] == CASES["py-validation"].sha256
    # Right in the files, and wrong because it changed one that the case does not allow.
    outside = result(outcomes["goes outside"])
    assert (outside["success"], outside["origin"]) == (False, "model")
    assert (outside["judgement"]["right"], outside["grade"]["outside"]) == (True, 1)


@pytest.mark.parametrize(
    ("scenario", "grade", "error"),
    [
        ("looks for another text", {"refused": "text not found"}, []),
        # Every file it needs is in the request.
        ("asks for a file", {"answer": "tools"}, []),
        ("writes no JSON", {"answer": "none"}, ["OUTPUT_INVALID"]),
    ],
)
def test_an_answer_that_does_not_serve_is_of_the_model(
    outcomes: dict[str, Outcome], scenario: str, grade: dict[str, str], error: list[str]
) -> None:
    end = result(outcomes[scenario])
    assert (end["success"], end["origin"]) == (False, "model")
    assert (end["grade"], end["error"]) == (grade, error)
    assert "judgement" not in end


@pytest.mark.parametrize("scenario", ["corrects", "has nothing to note", "ollama ends"])
def test_the_model_is_confirmed_after_each_answer(
    outcomes: dict[str, Outcome], scenario: str
) -> None:
    """Before the load, after it, after what it answered, whole or not, and at the end."""
    times = {"corrects": 2, "has nothing to note": 1, "ollama ends": 1}[scenario]
    identity = outcomes[scenario].result["identity"]
    assert (identity["state"], identity["looks"]) == ("same", times + 3)
    assert identity["loaded"] == identity["expected"] == FakeModel().digest


def test_what_the_machine_did_not_give_is_not_a_mistake(outcomes: dict[str, Outcome]) -> None:
    slow = result(outcomes["too slow"])
    assert (slow["success"], slow["origin"], slow["ended"]) == (False, "hardware", "time")
    # The second time in a row, because the first may be bad luck.
    memory = result(outcomes["no memory"])
    assert (memory["success"], memory["origin"]) == (False, "hardware")
    assert (memory["agent"], memory["failure"]) == ("executor", OUT_OF_MEMORY)


def test_a_failure_of_ollama_has_no_result(outcomes: dict[str, Outcome]) -> None:
    assert outcomes["ollama ends"].state == "interrupted"
    assert outcomes["ollama ends"].causes == ("provider: cut",)


def test_a_model_that_the_system_ended_lacked_memory(outcomes: dict[str, Outcome]) -> None:
    killed = outcomes["the model is killed"]
    assert (killed.state, killed.causes) == ("interrupted", (OUT_OF_MEMORY,))
