"""When an execution is a success, and whose failure it is (plan, sections 8.1 and 8.2)."""

from pathlib import Path
from typing import Any

import pytest
from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.execute import by_hardware, verdict
from docgen_eval.provider import NOT_LOADED, OUT_OF_MEMORY

END: dict[str, Any] = {
    "task": "COMPLETED",
    "ended": "finished",
    "failure": None,
    "lastAgent": "memory",
    "leaked": [],
    "judgement": {"right": True},
    "outside": [],
    "defects": [],
}
WRONG = {"judgement": {"right": False}}
FAILED = {"task": "FAILED", "lastAgent": "executor"}
CANCELLED = {"task": "CANCELLED"}


@pytest.mark.parametrize(
    ("change", "situation", "origin", "stopped_by"),
    [
        (WRONG, "completed, wrong", "model", None),
        ({"outside": [{"path": "x"}]}, "completed, wrong", "model", None),
        # The files are right, and the user still got a failure.
        ({**FAILED, "failure": "ITERATION_LIMIT"}, "right, not completed", "model", "verification"),
        ({**FAILED, "failure": "STEP_LIMIT"}, "right, not completed", "model", "executor"),
        ({**FAILED, **WRONG, "failure": "OUTPUT_INVALID"}, "wrong", "model", "executor"),
        ({**FAILED, **WRONG, "failure": "VALIDATION_FAILED"}, "wrong", "model", "verification"),
        ({**FAILED, **WRONG, "failure": "WRITE_FAILED"}, "wrong", "product", "docgen"),
        ({**FAILED, **WRONG, "failure": "TIMEOUT"}, "wrong", "product", "docgen"),
        ({**FAILED, **WRONG, "failure": OUT_OF_MEMORY}, "wrong", "hardware", "hardware"),
        ({**CANCELLED, **WRONG, "ended": "refused"}, "wrong", "model", "evaluator"),
        ({**CANCELLED, **WRONG, "ended": "operations"}, "wrong", "model", "evaluator"),
        ({**CANCELLED, **WRONG, "ended": "time"}, "wrong", "hardware", "evaluator"),
        # What a command left running changes files after DocGen said it was over.
        ({"ended": "unsettled"}, "right, not completed", "model", "evaluator"),
        ({"leaked": ["key"]}, "right", "product", "docgen"),
        ({"defects": ["files changed without an approval"]}, "right", "product", "docgen"),
    ],
)
def test_what_is_not_a_success_has_somebody_behind_it(
    change: dict[str, Any], situation: str, origin: str, stopped_by: str | None
) -> None:
    assert verdict({**END, **change}) == {
        "success": False,
        "situation": situation,
        "origin": origin,
        "stoppedBy": stopped_by,
    }


def test_a_success_has_nobody_to_blame() -> None:
    assert verdict(END) == {
        "success": True,
        "situation": "right",
        "origin": None,
        "stoppedBy": None,
    }


def test_a_model_that_does_not_load_twice_is_what_the_hardware_gives(tmp_path: Path) -> None:
    said = iter((NOT_LOADED, OUT_OF_MEMORY, OUT_OF_MEMORY))
    place = Workplace(tmp_path / "eval")
    key = Key("e1", "baseline", "a model", "a case", 1)

    def execute(key: Key, folder: Path) -> Outcome:
        return by_hardware(place.executions, key, next(said), {"facts": "f"})

    outcomes = [outcome for _, outcome in place.run([key], execute)]
    place.close()
    # Another reason is not the same twice in a row.
    assert [(o.state, *o.causes) for o in outcomes] == [
        ("interrupted", NOT_LOADED),
        ("interrupted", OUT_OF_MEMORY),
        ("concluded",),
    ]
    end = outcomes[-1].result
    assert (end["success"], end["origin"], end["failure"]) == (False, "hardware", OUT_OF_MEMORY)
    assert end["facts"] == "f"
