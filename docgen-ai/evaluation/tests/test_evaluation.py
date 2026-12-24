"""A key has one result, and the record never loses how it was reached (plan, section 6.4)."""

import json
from pathlib import Path

import pytest
from docgen_eval.evaluation import (
    RETRIES,
    EvaluationError,
    Executions,
    Key,
    Outcome,
    Workplace,
    evaluation_id,
    evaluator_sha256,
)
from docgen_eval.journal import Journal
from docgen_eval.zone import ZoneError

KEY = Key("e1", "baseline", "product+fake:1b", "py-validation", 1)
SECOND = Key("e1", "baseline", "product+fake:1b", "py-validation", 2)
DONE = Outcome("concluded", (), {"success": True})


@pytest.fixture
def executions(tmp_path: Path) -> Executions:
    return Executions(Journal(tmp_path / "executions.jsonl"))


def reread(tmp_path: Path) -> Executions:
    return Executions(Journal(tmp_path / "executions.jsonl"))


def test_a_result_is_the_only_one(executions: Executions, tmp_path: Path) -> None:
    attempt = executions.begin(KEY)
    executions.end(KEY, attempt, "concluded", success=False)

    for record in (executions, reread(tmp_path)):
        assert record.pending([KEY, SECOND]) == [SECOND]
        result = record.result(KEY)
        assert result is not None
        assert result["success"] is False
        with pytest.raises(EvaluationError):
            record.begin(KEY)
        with pytest.raises(EvaluationError):
            record.end(KEY, attempt, "concluded", success=True)


def test_an_execution_without_an_end_was_interrupted(tmp_path: Path) -> None:
    reread(tmp_path).begin(KEY)

    record = reread(tmp_path)
    assert record.recover() == [KEY]
    assert [a.state for a in record.attempts(KEY)] == ["interrupted"]
    assert record.attempts(KEY)[0].causes == ["the evaluator stopped before the end"]
    assert record.begin(KEY) == 2
    lines = [json.loads(line) for line in (tmp_path / "executions.jsonl").read_text().splitlines()]
    assert [(line["event"], line["attempt"]) for line in lines] == [
        ("begin", 1),
        ("end", 1),
        ("begin", 2),
    ]


def test_an_end_that_was_cut_is_an_interruption(tmp_path: Path) -> None:
    record = reread(tmp_path)
    record.end(KEY, record.begin(KEY), "concluded", success=True)
    path = tmp_path / "executions.jsonl"
    path.write_bytes(path.read_bytes()[:-20])

    record = reread(tmp_path)
    assert record.result(KEY) is None
    assert record.recover() == [KEY]
    assert record.begin(KEY) == 2


def test_interruptions_are_not_repeated_for_ever(executions: Executions) -> None:
    for _ in range(1 + RETRIES):
        assert executions.pending([KEY]) == [KEY]
        executions.end(KEY, executions.begin(KEY), "interrupted", ["infrastructure: OSError"])
    assert executions.pending([KEY]) == []
    assert executions.result(KEY) is None
    with pytest.raises(EvaluationError):
        executions.begin(KEY)


def test_an_invalid_execution_stops_until_its_cause_is_corrected(executions: Executions) -> None:
    executions.end(KEY, executions.begin(KEY), "concluded", success=True)
    executions.end(SECOND, executions.begin(SECOND), "invalid", ["initial state: notes"])
    third = Key("e1", "baseline", "product+fake:1b", "py-validation", 3)
    with pytest.raises(EvaluationError, match="void"):
        executions.begin(third)

    # The first one may have been reached by the same defect.
    executions.void([KEY, SECOND], "the data folder was not new")
    assert executions.pending([KEY, SECOND, third]) == [KEY, SECOND, third]
    assert executions.begin(KEY) == 2
    assert [a.state for a in executions.attempts(KEY)] == ["void", "running"]


def test_the_invalid_execution_of_another_evaluation_does_not_stop_this_one(
    executions: Executions,
) -> None:
    executions.end(KEY, executions.begin(KEY), "invalid", ["initial state: notes"])
    other = Key("e2", KEY.set, KEY.configuration, KEY.case, KEY.repetition)
    assert executions.begin(other) == 1


@pytest.mark.parametrize("state", ["concluded", "interrupted", "invalid"])
def test_only_what_has_no_result_has_a_cause(executions: Executions, state: str) -> None:
    attempt = executions.begin(KEY)
    causes = ["a cause"] if state == "concluded" else []
    with pytest.raises(EvaluationError):
        executions.end(KEY, attempt, state, causes)  # type: ignore[arg-type]


def test_the_first_request_comes_from_a_valid_execution(executions: Executions) -> None:
    about = {"product": "p1", "firstRequest": "aaa"}
    executions.end(KEY, executions.begin(KEY), "interrupted", ["infrastructure: OSError"], **about)
    assert executions.first_request("e1", KEY.case, "p1") == "aaa"
    assert executions.first_request("e1", KEY.case, "p2") is None
    assert executions.first_request("e1", "js-pagination", "p1") is None
    assert executions.first_request("e2", KEY.case, "p1") is None
    executions.end(KEY, executions.begin(KEY), "concluded", **about)
    executions.void([KEY], "a defect")
    # The interrupted attempt was not taken back.
    assert executions.first_request("e1", KEY.case, "p1") == "aaa"


def test_what_changes_a_result_changes_the_evaluation(tmp_path: Path) -> None:
    base = evaluation_id({"a": "1"}, "code", {"memory": 4}, "0.40.25")
    assert base == evaluation_id({"a": "1"}, "code", {"memory": 4}, "0.40.25")
    assert base != evaluation_id({"a": "2"}, "code", {"memory": 4}, "0.40.25")
    assert base != evaluation_id({"a": "1"}, "code", {"memory": 8}, "0.40.25")
    assert base != evaluation_id({"a": "1"}, "code", {"memory": 4}, "0.41.0")

    (tmp_path / "judge.py").write_text("1")
    (tmp_path / "report.py").write_text("1")
    before = evaluator_sha256(tmp_path)
    (tmp_path / "report.py").write_text("2")
    assert evaluator_sha256(tmp_path) == before
    (tmp_path / "judge.py").write_text("2")
    assert evaluator_sha256(tmp_path) != before


# ---------- running them ----------


def test_one_evaluator_at_a_time(tmp_path: Path) -> None:
    first = Workplace(tmp_path / "eval")
    with pytest.raises(EvaluationError):
        Workplace(tmp_path / "eval")
    first.close()
    Workplace(tmp_path / "eval").close()


def test_an_interruption_runs_again_and_a_result_does_not(tmp_path: Path) -> None:
    place = Workplace(tmp_path / "eval")
    asked: list[tuple[Key, Path]] = []

    def execute(key: Key, folder: Path) -> Outcome:
        asked.append((key, folder))
        if len(asked) == 1:
            raise ZoneError("/root/secret/path is gone")
        return DONE

    ran = [(key, outcome.state) for key, outcome in place.run([KEY, SECOND], execute)]
    assert ran == [(KEY, "interrupted"), (KEY, "concluded"), (SECOND, "concluded")]
    assert list(place.run([KEY, SECOND], execute)) == []
    # Every attempt has a new folder, and the paths of the machine stay in it.
    assert len({folder for _, folder in asked}) == 3
    record = (tmp_path / "eval" / "executions.jsonl").read_text()
    assert "infrastructure: ZoneError" in record
    assert "secret" not in record
    assert "secret" in (asked[0][1] / "failure.txt").read_text()


def test_a_defect_of_the_evaluator_is_not_a_result(tmp_path: Path) -> None:
    place = Workplace(tmp_path / "eval")

    def execute(key: Key, folder: Path) -> Outcome:
        raise KeyError("status")

    ran = [(key, outcome.state) for key, outcome in place.run([KEY, SECOND], execute)]
    assert ran == [(KEY, "invalid")]
    assert place.executions.attempts(KEY)[0].causes == ["evaluator: KeyError"]
    with pytest.raises(EvaluationError):
        next(place.run([SECOND], execute))
