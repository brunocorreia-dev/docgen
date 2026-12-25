"""When an execution is a success, and whose failure it is (plan, sections 8.1 and 8.2)."""

from typing import Any

import pytest
from docgen_eval.execute import OUT_OF_MEMORY, verdict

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
