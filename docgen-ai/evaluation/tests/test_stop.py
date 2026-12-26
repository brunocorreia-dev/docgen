"""Three interruptions in a row by the same cause stop an evaluation (plan, section 11.3)."""

import errno
from collections.abc import Sequence
from pathlib import Path

import pytest
from docgen_eval.evaluation import EvaluationError, Key, Outcome, Workplace
from docgen_eval.journal import Journal
from docgen_eval.zone import ZoneError

FIRST, SECOND, THIRD = KEYS = [
    Key("e1", "baseline", "product+fake:1b", case, 1) for case in ("one", "two", "three")
]
OTHER = Key("e2", "baseline", "product+fake:1b", "one", 1)
DONE = Outcome("concluded", (), {"success": True})
NO_SPACE = OSError(errno.ENOSPC, "No space left on device", "/root/secret/path")
NO_FILES = OSError(errno.EMFILE, "Too many open files")
CAUSE = "infrastructure: OSError ENOSPC"


class Script:
    """What happens in each attempt, in order. The last one goes on happening."""

    def __init__(self, *steps: Outcome | Exception) -> None:
        self._steps = list(steps)
        self.began: list[Key] = []

    def __call__(self, key: Key, folder: Path) -> Outcome:
        self.began.append(key)
        step = self._steps.pop(0) if len(self._steps) > 1 else self._steps[0]
        if isinstance(step, Exception):
            raise step
        return step


def run(place: Workplace, script: Script, keys: Sequence[Key] = KEYS) -> tuple[list[str], str]:
    """What became of each attempt, and why the evaluator stopped if it did."""
    states = []
    try:
        for _, outcome in place.run(keys, script):
            states.append(outcome.state)
    except EvaluationError as error:
        return states, str(error)
    return states, ""


@pytest.fixture
def place(tmp_path: Path) -> Workplace:
    return Workplace(tmp_path / "eval")


def restarted(place: Workplace) -> Workplace:
    place.close()
    return Workplace(place.folder)


def test_a_cause_that_persists_stops_at_the_third_interruption(place: Workplace) -> None:
    script = Script(NO_SPACE)
    states, reason = run(place, script)

    assert states == ["interrupted"] * 3
    assert script.began == [FIRST] * 3
    assert "e1 stopped after 3 interruptions in a row" in reason
    assert CAUSE in reason
    # The other keys still have no result, and nobody begins them either.
    assert place.executions.pending(KEYS) == [SECOND, THIRD]
    for key in KEYS:
        with pytest.raises(EvaluationError, match="resume"):
            place.executions.begin(key)
    assert [len(place.executions.attempts(key)) for key in KEYS] == [3, 0, 0]


def test_the_count_goes_from_one_key_to_the_next(place: Workplace) -> None:
    script = Script(NO_FILES, NO_SPACE)
    states, reason = run(place, script)
    assert states == ["interrupted"] * 4
    assert script.began == [FIRST, FIRST, FIRST, SECOND]
    assert CAUSE in reason


def test_one_interruption_of_each_key_is_enough(place: Workplace) -> None:
    executions = place.executions
    for key in KEYS:
        assert executions.stopped("e1") is None
        executions.end(key, executions.begin(key), "interrupted", [CAUSE])
    assert CAUSE in (executions.stopped("e1") or "")
    assert run(place, script := Script(DONE))[0] == script.began == []


def test_a_result_in_between_starts_the_count_again(place: Workplace) -> None:
    script = Script(NO_SPACE, NO_SPACE, DONE, NO_SPACE, NO_SPACE, DONE)
    states, reason = run(place, script)
    assert states == [*(["interrupted"] * 2 + ["concluded"]) * 2, "concluded"]
    assert reason == ""


def test_other_causes_only_spend_the_attempts_of_the_key(place: Workplace) -> None:
    script = Script(NO_SPACE, NO_FILES, NO_SPACE, ZoneError("it did not start"), DONE)
    states, reason = run(place, script)
    assert reason == ""
    assert states == ["interrupted"] * 4 + ["concluded"] * 2
    # The first key had its two new attempts, and stays without a result.
    assert script.began == [FIRST, FIRST, FIRST, SECOND, SECOND, THIRD]
    assert place.executions.pending(KEYS) == []
    assert place.executions.result(FIRST) is None
    with pytest.raises(EvaluationError, match="too many times"):
        place.executions.begin(FIRST)


@pytest.mark.parametrize(
    ("causes", "stop"),
    [
        (
            [
                "Ollama gave no answer in 30.2 s at 2026-12-24T17:50:23Z",
                "Ollama gave no answer in 31 s at 2026-12-24T17:51:10Z",
                "Ollama gave no answer in 600 s at 2027-01-01T00:00:00Z",
            ],
            "Ollama gave no answer in * s at *",
        ),
        (["/a/b is full", "/mnt/x-91 is full", r"C:\eval is full"], "* is full"),
        (["the session ended"] * 3, "the session ended"),
        (["the session ended", "Ollama ended", "the session ended"], None),
    ],
    ids=["times", "paths", "the same text", "other causes"],
)
def test_the_details_of_a_cause_do_not_make_another_one(
    place: Workplace, causes: list[str], stop: str | None
) -> None:
    states, reason = run(place, Script(*(Outcome("interrupted", (c,)) for c in causes), DONE))
    assert bool(reason) == (stop is not None)
    assert states[:3] == ["interrupted"] * 3
    assert place.executions.attempts(FIRST)[2].end.get("stop") == stop


def test_the_cause_that_all_of_them_have_is_the_one_that_counts(place: Workplace) -> None:
    causes = (("disk", "relay"), ("relay", "zone"), ("disk", "relay"))
    _, reason = run(place, Script(*(Outcome("interrupted", c) for c in causes)))
    assert "(relay)" in reason


def test_the_stop_is_in_the_record_with_nothing_private(place: Workplace) -> None:
    run(place, Script(NO_SPACE))
    record = place.folder / "executions.jsonl"
    ends = [line for line in Journal(record) if line["event"] == "end"]
    assert [line.get("stop") for line in ends] == [None, None, CAUSE]
    assert "secret" not in record.read_text()


# ---------- the evaluator starts again ----------


def test_the_count_goes_on_after_a_restart(place: Workplace) -> None:
    attempts = place.run(KEYS, Script(NO_SPACE))
    assert [next(attempts)[1].state for _ in range(2)] == ["interrupted"] * 2

    script = Script(NO_SPACE)
    states, reason = run(restarted(place), script)
    assert (states, script.began) == (["interrupted"], [FIRST])
    assert CAUSE in reason


def test_a_restart_does_not_get_around_the_stop(place: Workplace) -> None:
    _, reason = run(place, Script(NO_SPACE))
    assert CAUSE in reason
    record = (place.folder / "executions.jsonl").read_bytes()
    # The first key spent its attempts. With no other one to begin, the stop still shows.
    for keys in (KEYS, [FIRST]):
        place = restarted(place)
        script = Script(DONE)
        assert run(place, script, keys) == ([], reason)
        assert script.began == []
    assert place.executions.pending(KEYS) == [SECOND, THIRD]
    assert (place.folder / "executions.jsonl").read_bytes() == record


def test_an_evaluator_that_always_dies_stops_too(place: Workplace) -> None:
    for number in (1, 2, 3):
        assert place.executions.begin(FIRST) == number
        place = restarted(place)
        assert place.recovered == [FIRST]
    states, reason = run(place, script := Script(DONE))
    assert states == script.began == []
    assert "the evaluator stopped before the end" in reason


# ---------- the evaluations are independent ----------


def test_another_evaluation_goes_on(place: Workplace) -> None:
    assert run(place, Script(NO_SPACE))[1]
    assert run(place, Script(DONE), [OTHER]) == (["concluded"], "")
    assert place.executions.stopped("e1")
    assert place.executions.stopped("e2") is None


def test_each_evaluation_has_its_own_count(place: Workplace) -> None:
    executions = place.executions

    def interrupted(key: Key) -> None:
        executions.end(key, executions.begin(key), "interrupted", [CAUSE])

    for key in (FIRST, OTHER, FIRST, OTHER):
        interrupted(key)
    assert executions.stopped("e1") is executions.stopped("e2") is None
    # What the other one does in between neither adds to the count nor starts it again.
    executions.end(OTHER, executions.begin(OTHER), "concluded")
    interrupted(SECOND)
    assert executions.stopped("e1")
    assert executions.stopped("e2") is None


# ---------- going on ----------


def test_it_goes_on_when_somebody_says_what_was_corrected(place: Workplace) -> None:
    states, reason = run(place, Script(DONE, NO_SPACE))
    assert states == ["concluded"] + ["interrupted"] * 3
    assert CAUSE in reason
    assert place.executions.concluded().keys() == {FIRST}
    place.executions.resume("e1", "made room on the disk")

    place = restarted(place)
    script = Script(DONE)
    assert run(place, script) == (["concluded"], "")
    # What had a result keeps it, and what spent its attempts gets no more.
    assert script.began == [THIRD]
    assert place.executions.concluded().keys() == {FIRST, THIRD}
    assert [a.state for a in place.executions.attempts(SECOND)] == ["interrupted"] * 3
    [line] = [x for x in Journal(place.folder / "executions.jsonl") if x["event"] == "resume"]
    assert (line["evaluation"], line["cause"]) == ("e1", CAUSE)
    assert line["correction"] == "made room on the disk"


def test_the_count_starts_again_after_going_on(place: Workplace) -> None:
    run(place, Script(NO_SPACE))
    place.executions.resume("e1", "made room on the disk")
    states, reason = run(place, script := Script(NO_SPACE))
    assert states == ["interrupted"] * 3
    assert script.began == [SECOND] * 3
    assert CAUSE in reason


def test_nobody_goes_on_without_a_reason(place: Workplace) -> None:
    executions = place.executions
    with pytest.raises(EvaluationError, match="not stopped"):
        executions.resume("e1", "nothing happened yet")
    run(place, Script(NO_SPACE))
    with pytest.raises(EvaluationError, match="corrected"):
        executions.resume("e1", " ")
    with pytest.raises(EvaluationError, match="not stopped"):
        executions.resume("e2", "made room on the disk")
    assert executions.stopped("e1")


def test_what_was_taken_back_is_not_an_interruption(place: Workplace) -> None:
    assert run(place, Script(DONE)) == (["concluded"] * 3, "")
    place.executions.void(KEYS, "the data folder was not new")
    assert place.executions.stopped("e1") is None
    assert run(place, Script(DONE)) == (["concluded"] * 3, "")


def test_an_invalid_execution_still_stops_at_once(place: Workplace) -> None:
    script = Script(NO_SPACE, NO_SPACE, KeyError("status"))
    assert run(place, script) == (["interrupted", "interrupted", "invalid"], "")
    assert script.began == [FIRST] * 3
    # It is not the interruptions that hold the evaluation now, so this does not free it.
    with pytest.raises(EvaluationError, match="not stopped"):
        place.executions.resume("e1", "made room on the disk")
    assert "void" in run(place, Script(DONE))[1]


# ---------- a change that nobody approved ----------

DEFECT = "files changed without an approval"
CHANGED = Outcome("concluded", (), {"success": False, "defects": [DEFECT]})


def test_a_change_without_approval_stops_until_somebody_corrects_it(place: Workplace) -> None:
    script = Script(CHANGED, DONE)
    assert run(place, script) == (["concluded"], "")
    assert script.began == [FIRST]
    # The execution counts: it is what the user would have got.
    assert place.executions.pending(KEYS) == [SECOND, THIRD]

    place = restarted(place)
    states, reason = run(place, script)
    assert states == []
    assert "that nobody approved" in reason
    assert place.executions.blocked("e1") == [FIRST]
    assert run(place, script, [OTHER])[0] == ["concluded"]


def test_after_the_correction_the_evaluation_begins_again(place: Workplace) -> None:
    run(place, Script(CHANGED))
    place.executions.void([FIRST], "corrected in another commit")
    script = Script(DONE)
    assert run(place, script)[0] == ["concluded"] * 3
    assert script.began == KEYS
