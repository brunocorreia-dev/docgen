"""A record that was damaged stops the evaluator: nothing with a result runs again (plan, 6.4)."""

import os
from pathlib import Path
from typing import Any

import pytest
from docgen_eval.evaluation import Executions, Key, Outcome, Workplace
from docgen_eval.journal import Journal, JournalError, private_folder

FIRST, SECOND, THIRD = KEYS = [
    Key("e1", "baseline", "product+fake:1b", case, 1) for case in ("one", "two", "three")
]
CUT = b'{"event": "end", "at": "2026-12-24T'


class Agent:
    """Concludes everything, and remembers what it was asked."""

    def __init__(self) -> None:
        self.asked: list[Key] = []

    def __call__(self, key: Key, folder: Path) -> Outcome:
        self.asked.append(key)
        return Outcome("concluded", (), {"success": key != SECOND})


def record_of(folder: Path) -> Path:
    return folder / "executions.jsonl"


def finished(folder: Path, keys: list[Key] = KEYS) -> Path:
    place = Workplace(folder)
    assert len(list(place.run(keys, Agent()))) == len(keys)
    place.close()
    return folder


# ---------- what goes on ----------


def test_a_whole_record_gives_back_every_result(tmp_path: Path) -> None:
    folder = finished(tmp_path / "eval")
    record = record_of(folder).read_bytes()
    for _ in range(3):
        place = Workplace(folder)
        assert place.recovered == []
        assert {key: r["success"] for key, r in place.executions.concluded().items()} == {
            FIRST: True,
            SECOND: False,
            THIRD: True,
        }
        agent = Agent()
        assert list(place.run(KEYS, agent)) == agent.asked == []
        place.close()
    assert record_of(folder).read_bytes() == record


def test_a_crash_is_recovered_and_stays_recovered(tmp_path: Path) -> None:
    """The evaluator died while it wrote the end of the second execution."""
    folder = finished(tmp_path / "eval", [FIRST])
    place = Workplace(folder)
    private_folder(place.place(SECOND, place.executions.begin(SECOND)))
    place.close()
    with record_of(folder).open("ab") as file:
        file.write(CUT)

    place = Workplace(folder)
    assert place.recovered == [SECOND]
    agent = Agent()
    assert len(list(place.run(KEYS, agent))) == 2
    assert agent.asked == [SECOND, THIRD]
    place.close()

    for _ in range(2):
        place = Workplace(folder)
        assert place.recovered == []
        assert place.executions.concluded().keys() == set(KEYS)
        assert [a.state for a in place.executions.attempts(SECOND)] == ["interrupted", "concluded"]
        place.close()
    assert record_of(folder).read_bytes().splitlines()[3] == CUT


@pytest.mark.parametrize("event", ["begin", "end"])
def test_a_crash_at_any_byte_of_a_line_is_recovered(tmp_path: Path, event: str) -> None:
    folder = finished(tmp_path / "eval", [FIRST])
    before = record_of(folder).read_bytes()
    place = Workplace(folder)
    place.executions.begin(SECOND)
    if event == "end":
        before = record_of(folder).read_bytes()
        private_folder(place.place(SECOND, 1))
        place.executions.end(SECOND, 1, "concluded")
    place.close()
    line = record_of(folder).read_bytes().removeprefix(before)

    for size in range(len(line) - 1):
        record_of(folder).write_bytes(before + line[:size])
        place = Workplace(folder)
        assert place.recovered == ([SECOND] if event == "end" else [])
        assert place.executions.concluded().keys() == {FIRST}
        assert place.executions.pending(KEYS) == [SECOND, THIRD]
        place.close()


def test_a_full_disk_while_the_end_is_written_is_a_crash(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    place = Workplace(tmp_path / "eval")
    write = os.write

    def execute(key: Key, folder: Path) -> Outcome:
        monkeypatch.setattr(os, "write", lambda file, data: write(file, data[: len(data) // 2]))
        return Agent()(key, folder)

    with pytest.raises(OSError, match="cut while it was written"):
        list(place.run(KEYS, execute))
    monkeypatch.undo()
    # It is not on the disk, so it is not a result here either.
    assert place.executions.result(FIRST) is None
    place.close()

    place = Workplace(tmp_path / "eval")
    assert place.recovered == [FIRST]
    assert place.executions.pending(KEYS) == KEYS


def test_the_record_goes_on_in_another_machine(tmp_path: Path) -> None:
    """Only the record is published. The folders of the attempts stay where they were."""
    folder = private_folder(tmp_path / "other")
    record_of(folder).write_bytes(record_of(finished(tmp_path / "eval", [FIRST])).read_bytes())
    agent = Agent()
    list(Workplace(folder).run(KEYS, agent))
    assert agent.asked == [SECOND, THIRD]


# ---------- what does not ----------


def test_the_damaged_end_of_an_execution_does_not_run_it_again(tmp_path: Path) -> None:
    folder = finished(tmp_path / "eval")
    whole = record_of(folder).read_bytes()
    lines = whole.splitlines(keepends=True)
    lines[1] = lines[1][:40] + b"\0\0\0" + lines[1][43:]
    damaged = b"".join(lines)
    record_of(folder).write_bytes(damaged)

    kept = []
    for _ in range(2):
        with pytest.raises(JournalError, match="from line 2 on") as refusal:
            Workplace(folder)
        kept.append(refusal)
        assert record_of(folder).read_bytes() == damaged
    # The folder is free, even for who still holds the errors, to try with the file put right.
    record_of(folder).write_bytes(whole)
    assert Workplace(folder).executions.concluded().keys() == set(KEYS)


def test_no_damage_brings_back_what_has_a_result(tmp_path: Path) -> None:
    """Each byte of the record changed, and the record cut at each byte."""
    folder = finished(tmp_path / "eval", [FIRST, SECOND])
    record = record_of(folder)
    whole = record.read_bytes()
    changed = (whole[:n] + bytes([whole[n] ^ 1]) + whole[n + 1 :] for n in range(len(whole)))
    shorter = (whole[:n] for n in range(len(whole) - 1))
    for damaged in (*changed, *shorter):
        record.write_bytes(damaged)
        with pytest.raises(JournalError):
            Workplace(folder)
        assert record.read_bytes() == damaged
    # The end of the last line says nothing, so nothing is lost with it.
    record.write_bytes(whole[:-1])
    assert Workplace(folder).executions.concluded().keys() == {FIRST, SECOND}


@pytest.mark.parametrize("left", [0, 1, 2, 3, 4, 5])
def test_lines_lost_from_the_end_are_missed(tmp_path: Path, left: int) -> None:
    """What is left is a good record of fewer executions. The folders of the others tell."""
    folder = finished(tmp_path / "eval")
    lines = record_of(folder).read_bytes().splitlines(keepends=True)
    record_of(folder).write_bytes(b"".join(lines[:left]))
    with pytest.raises(JournalError, match=r"lost the lines of attempts/[0-9a-f]+/1"):
        Workplace(folder)
    record_of(folder).unlink()
    with pytest.raises(JournalError, match="lost"):
        Workplace(folder)


def test_nothing_goes_on_if_the_record_is_damaged_meanwhile(tmp_path: Path) -> None:
    place = Workplace(tmp_path / "eval")
    record = record_of(place.folder)
    agent = Agent()

    def execute(key: Key, folder: Path) -> Outcome:
        if key == SECOND:
            record.write_bytes(record.read_bytes().replace(b'"success": true', b'"success": null'))
        return agent(key, folder)

    with pytest.raises(JournalError, match="from line 2 on"):
        list(place.run(KEYS, execute))
    assert agent.asked == [FIRST, SECOND]
    assert record.read_bytes().count(b"\n") == 3


# ---------- lines that are whole, and do not make a history ----------

KEY: dict[str, Any] = {
    "evaluation": "e1",
    "set": "baseline",
    "configuration": "product+fake:1b",
    "case": "one",
    "repetition": 1,
}
BEGIN = {"event": "begin", "key": KEY, "attempt": 1}
END = {"event": "end", "key": KEY, "attempt": 1, "state": "concluded", "causes": []}
CAUSED = {**END, "causes": ["a cause"]}
INTERRUPTED, INVALID = ({**CAUSED, "state": state} for state in ("interrupted", "invalid"))
VOID = {**CAUSED, "event": "void", "state": "void"}
RESUME = {"event": "resume", "evaluation": "e1", "cause": "a cause", "correction": "a correction"}
AGAIN = {**BEGIN, "attempt": 2}
ANOTHER = {**BEGIN, "key": {**KEY, "case": "two"}}
STOPPED = tuple({**line, "attempt": n} for n in (1, 2, 3) for line in (BEGIN, INTERRUPTED))
"""Three interruptions by the same cause. The key has no attempts left."""


def without(line: dict[str, Any], name: str) -> dict[str, Any]:
    return {field: value for field, value in line.items() if field != name}


def history(tmp_path: Path, *lines: dict[str, Any]) -> Executions:
    journal = Journal(tmp_path / "executions.jsonl")
    for line in lines:
        journal.append(line)
    return Executions(journal)


@pytest.mark.parametrize(
    ("lines", "states"),
    [
        ((BEGIN, END, ANOTHER), ["concluded", "running"]),
        ((BEGIN, INTERRUPTED, AGAIN, {**END, "attempt": 2}), ["interrupted", "concluded"]),
        ((BEGIN, INVALID, VOID, AGAIN), ["void", "running"]),
        ((BEGIN, END, VOID, AGAIN), ["void", "running"]),
        ((*STOPPED, RESUME, ANOTHER), ["interrupted"] * 3 + ["running"]),
    ],
    ids=["concluded", "interrupted", "invalid", "taken back", "resumed"],
)
def test_what_the_evaluator_writes_is_a_history(
    tmp_path: Path, lines: tuple[dict[str, Any], ...], states: list[str]
) -> None:
    assert [attempt.state for _, attempt in history(tmp_path, *lines).all()] == states


NOT_A_HISTORY: dict[str, tuple[dict[str, Any], ...]] = {
    # Another structure.
    "another record": ({"n": 1},),
    "another event": ({**BEGIN, "event": "start"},),
    "no key": (without(BEGIN, "key"),),
    "no attempt": (without(BEGIN, "attempt"),),
    "an attempt that is a text": ({**BEGIN, "attempt": "1"},),
    "a key that is a text": ({**BEGIN, "key": "e1"},),
    "half a key": ({**BEGIN, "key": without(KEY, "case")},),
    "more than a key": ({**BEGIN, "key": {**KEY, "seed": 1}},),
    "a set that does not exist": ({**BEGIN, "key": {**KEY, "set": "other"}},),
    "a repetition that is a text": ({**BEGIN, "key": {**KEY, "repetition": "1"}},),
    "no state": (BEGIN, without(END, "state")),
    "no causes": (BEGIN, without(END, "causes")),
    "causes that are a text": (BEGIN, {**INTERRUPTED, "causes": "a cause"}),
    "a cause that is not a text": (BEGIN, {**INTERRUPTED, "causes": [1]}),
    "resumed without a correction": (*STOPPED, without(RESUME, "correction")),
    "resumed without a cause": (*STOPPED, without(RESUME, "cause")),
    "a correction that is not a text": (*STOPPED, {**RESUME, "correction": True}),
    # An end, and nothing that it is the end of.
    "an end alone": (END,),
    "the end of another attempt": (BEGIN, {**END, "attempt": 2}),
    "the end of another key": (BEGIN, {**END, "key": {**KEY, "case": "two"}}),
    "nothing to take back": (VOID,),
    # The same thing twice.
    "begins twice": (BEGIN, BEGIN),
    "begins again while it runs": (BEGIN, AGAIN),
    "concluded twice": (BEGIN, END, END),
    "interrupted twice": (BEGIN, INTERRUPTED, INTERRUPTED),
    "taken back twice": (BEGIN, END, VOID, VOID),
    # One thing after another that it cannot follow.
    "the second attempt first": (AGAIN,),
    "the first attempt again": (BEGIN, INTERRUPTED, BEGIN),
    "begins again with a result": (BEGIN, END, AGAIN),
    "concluded after interrupted": (BEGIN, INTERRUPTED, END),
    "an interruption taken back": (BEGIN, INTERRUPTED, VOID),
    "taken back while it runs": (BEGIN, VOID),
    "begins again after invalid": (BEGIN, INVALID, AGAIN),
    "another begins after invalid": (BEGIN, INVALID, ANOTHER),
    "resumed after one interruption": (BEGIN, INTERRUPTED, RESUME),
    # An end that does not say what an end says.
    "ends running": (BEGIN, {**END, "state": "running"}),
    "ends taken back": (BEGIN, {**CAUSED, "state": "void"}),
    "concluded with a cause": (BEGIN, CAUSED),
    "interrupted without a cause": (BEGIN, {**INTERRUPTED, "causes": []}),
}


@pytest.mark.parametrize("lines", NOT_A_HISTORY.values(), ids=NOT_A_HISTORY)
def test_what_is_not_a_history_is_refused(
    tmp_path: Path, lines: tuple[dict[str, Any], ...]
) -> None:
    with pytest.raises(JournalError, match=rf"^executions\.jsonl, line {len(lines)}: "):
        history(tmp_path, *lines)


def test_the_first_line_that_does_not_fit_is_the_one_told(tmp_path: Path) -> None:
    """Nothing had stopped the evaluation, so nobody could have resumed it."""
    with pytest.raises(JournalError, match=r"^executions\.jsonl, line 3: e1 was not stopped"):
        history(tmp_path, BEGIN, INTERRUPTED, RESUME, AGAIN)
