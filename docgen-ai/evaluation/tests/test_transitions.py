"""What is read follows the rules of what is written (plan, sections 6.4 and 11.3).

The journal itself writes every line here, so no file is damaged. What some of them say, one after
the other, is what the evaluator would not have done.
"""

import errno
from collections.abc import Iterable, Iterator
from contextlib import suppress
from dataclasses import asdict
from pathlib import Path
from typing import Any

import pytest
from docgen_eval.evaluation import EvaluationError, Executions, Key, Outcome, Workplace
from docgen_eval.journal import Journal, JournalError, private_folder

Line = dict[str, Any]

FULL = "infrastructure: OSError ENOSPC"
FILES = "infrastructure: OSError EMFILE"
ZONE = "infrastructure: ZoneError"
DEFECT = "evaluator: KeyError"


def key(case: str, evaluation: str = "e1") -> Key:
    return Key(evaluation, "baseline", "product+fake:1b", case, 1)


KEYS = ONE, TWO, THREE, FOUR = [key(case) for case in ("one", "two", "three", "four")]


# ---------- lines ----------


def begins(case: str, attempt: int = 1, evaluation: str = "e1") -> Line:
    return {"event": "begin", "key": asdict(key(case, evaluation)), "attempt": attempt}


def ends(
    case: str, attempt: int = 1, state: str = "concluded", *causes: str, evaluation: str = "e1"
) -> Line:
    about = {"key": asdict(key(case, evaluation)), "attempt": attempt}
    return {"event": "end", **about, "state": state, "causes": [*causes]}


def voids(case: str, attempt: int = 1, cause: str = "the data folder was not new") -> Line:
    return {**ends(case, attempt, "void", cause), "event": "void"}


def resumes(
    cause: str = FULL, correction: str = "made room on the disk", evaluation: str = "e1"
) -> Line:
    return {"event": "resume", "evaluation": evaluation, "cause": cause, "correction": correction}


def judged(checks: str, *, right: bool) -> Line:
    """What the record keeps of a judgement, with the hash of the checks that were used."""
    return {"judgement": {"case": checks, "right": right}, "success": right}


def judges(
    case: str, checks: str = "new", attempt: int = 1, reason: str = "it did not accept a tuple"
) -> Line:
    about = {"key": asdict(key(case)), "attempt": attempt, "reason": reason}
    return {"event": "judge", **about, **judged(checks, right=True)}


def extends(hours: Any = 2, reason: str = "the machine is slower than the one of the plan") -> Line:
    return {"event": "extend", "evaluation": "e1", "phase": "F1", "hours": hours, "reason": reason}


def cut(case: str, *attempts: int, cause: str = FULL, evaluation: str = "e1") -> list[Line]:
    """Attempts that began and were interrupted, one after the other."""
    lines = []
    for attempt in attempts:
        lines.append(begins(case, attempt, evaluation))
        lines.append(ends(case, attempt, "interrupted", cause, evaluation=evaluation))
    return lines


SPENT = cut("one", 1, 2, 3)
"""The evaluation stopped, and the key has no attempts left."""
SPREAD = [*cut("one", 1), *cut("two", 1), *cut("three", 1)]
"""The evaluation stopped, and every key has attempts left."""
CAUSES = [*cut("one", 1), *cut("one", 2, cause=FILES), *cut("one", 3, cause=ZONE)]
"""The evaluation goes on, and the key has no attempts left."""
INVALID = [begins("one"), ends("one", 1, "invalid", DEFECT)]
JUDGED = [begins("one"), {**ends("one"), **judged("old", right=False), "tree": "t"}]


def written(folder: Path, lines: Iterable[Line]) -> Journal:
    """The record of the evaluator with these lines, whatever they say."""
    journal = Journal(folder / "executions.jsonl")
    journal.path.touch()
    for line in lines:
        journal.append(line)
    return journal


def ask(executions: Executions, line: Line) -> None:
    """Asks the evaluator to do what the line says."""
    match line:
        case {"event": "begin", "key": about}:
            executions.begin(Key(**about))
        case {
            "event": "end",
            "key": about,
            "attempt": number,
            "state": state,
            "causes": causes,
            **result,
        }:
            executions.end(Key(**about), number, state, causes, **result)
        case {"event": "void", "key": about, "causes": [cause]}:
            executions.void([Key(**about)], cause)
        case {"event": "resume", "evaluation": evaluation, "correction": correction}:
            executions.resume(evaluation, correction)
        case {"event": "judge", "key": about, "attempt": number, "reason": reason, **result}:
            result.pop("event", None)
            executions.judge(Key(**about), number, reason, **result)
        case {"event": "extend", "phase": phase, "hours": hours, "reason": reason}:
            executions.extend("e1", phase, hours, reason)


def state(executions: Executions) -> dict[str, Any]:
    """The answers to everything that is asked about a record."""
    keys = [*KEYS, *(key(k.case, "e2") for k in KEYS)]
    return {
        "attempts": list(executions.all()),
        "results": executions.concluded(),
        "pending": executions.pending(keys),
        "spent": [k for k in keys if executions.spent(k)],
        "invalid": [executions.blocked(evaluation) for evaluation in ("e1", "e2")],
        "stopped": [executions.stopped(evaluation) for evaluation in ("e1", "e2")],
        "more": [executions.more("e1", phase) for phase in ("F1", "F2")],
    }


# ---------- what the rules do not allow ----------

NOTHING_TO_RESUME = "e1 was not stopped by interruptions"
ANOTHER_CAUSE = "e1 was stopped by another cause"
NOT_SAID = "the record needs to say what was corrected"
STOPPED = "e1 stopped after 3 interruptions in a row by the same cause, and nobody resumed it"
NOT_VOIDED = "e1 has an invalid execution, and nobody voided it"
TOO_MANY = "was interrupted too many times"
ALREADY = "is running or already has a result"
NOT_THE_STOP = "did not stop the evaluation by that cause"
NEEDS_A_CAUSE = "only an execution without a result has a cause, and it needs one"
NO_RESULT = "attempt 1 has no result to judge again"
SAME_CHECKS = "was already judged by these checks, or never was"
NOT_SAID_WHY = "the record needs to say what was wrong with the checks"
NO_TIME = "more time for a phase needs its hours and a reason"

REFUSED: dict[str, tuple[list[Line], Line, str]] = {
    # Resumed, with nothing to resume.
    "resumed before any execution": ([], resumes(), NOTHING_TO_RESUME),
    "resumed after one interruption": (cut("one", 1), resumes(), NOTHING_TO_RESUME),
    "resumed after two interruptions": (cut("one", 1, 2), resumes(), NOTHING_TO_RESUME),
    "resumed after three causes": (CAUSES, resumes(), NOTHING_TO_RESUME),
    "resumed after a result in between": (
        [*cut("one", 1, 2), begins("two"), ends("two"), *cut("one", 3)],
        resumes(),
        NOTHING_TO_RESUME,
    ),
    "resumed twice": ([*SPENT, resumes()], resumes(), NOTHING_TO_RESUME),
    "resumed after an invalid execution": (INVALID, resumes(), NOTHING_TO_RESUME),
    "another evaluation resumed": (
        SPENT,
        resumes(evaluation="e2"),
        "e2 was not stopped by interruptions",
    ),
    # Resumed, and nobody said what was corrected.
    "resumed with an empty correction": (SPENT, resumes(correction=""), NOT_SAID),
    "resumed with a blank correction": (SPENT, resumes(correction=" \t\n"), NOT_SAID),
    # Begun in an evaluation that stopped.
    "the next key begins after the stop": (SPENT, begins("two"), STOPPED),
    "the spent key begins after the stop": (SPENT, begins("one", 4), STOPPED),
    "a key with attempts left begins after the stop": (SPREAD, begins("one", 2), STOPPED),
    "a key begins after the second stop": (
        [*SPENT, resumes(), *cut("two", 1, 2, 3)],
        begins("three"),
        STOPPED,
    ),
    "a key begins after the stop and a late result": (
        [begins("four"), *SPENT, ends("four")],
        begins("two"),
        STOPPED,
    ),
    "a key begins after the stop and a late interruption": (
        [begins("four"), *SPENT, ends("four", 1, "interrupted", FILES)],
        begins("two"),
        STOPPED,
    ),
    "a key begins after an invalid execution, with the interruptions resumed": (
        [begins("four"), *SPENT, ends("four", 1, "invalid", DEFECT), resumes()],
        begins("two"),
        NOT_VOIDED,
    ),
    "a key begins after the stop, with the invalid execution voided": (
        [begins("four"), *SPENT, ends("four", 1, "invalid", DEFECT), voids("four")],
        begins("two"),
        STOPPED,
    ),
    # Begun again.
    "a key begins again with a result": ([begins("one"), ends("one")], begins("one", 2), ALREADY),
    "a key begins again while it runs": ([begins("one")], begins("one", 2), ALREADY),
    "a fourth attempt": (CAUSES, begins("one", 4), TOO_MANY),
    "a fourth attempt after it was resumed": ([*SPENT, resumes()], begins("one", 4), TOO_MANY),
    "a fourth attempt after it was resumed and went on": (
        [*SPENT, resumes(), begins("two"), ends("two")],
        begins("one", 4),
        TOO_MANY,
    ),
    # Ended, and the line says that it stopped the evaluation.
    "a stop at the first interruption": (
        [begins("one")],
        {**ends("one", 1, "interrupted", FULL), "stop": FULL},
        NOT_THE_STOP,
    ),
    "a stop with a result": ([begins("one")], {**ends("one"), "stop": FULL}, NOT_THE_STOP),
    # Ended or taken back, without a reason.
    "interrupted by an empty cause": (
        [begins("one")],
        ends("one", 1, "interrupted", ""),
        NEEDS_A_CAUSE,
    ),
    "invalid by a blank cause": (
        [begins("one")],
        ends("one", 1, "invalid", DEFECT, " "),
        NEEDS_A_CAUSE,
    ),
    "taken back by a blank cause": (
        [begins("one"), ends("one")],
        voids("one", cause=" "),
        NEEDS_A_CAUSE,
    ),
    # Judged again.
    "judged before it began": ([], judges("one"), NO_RESULT),
    "judged while it runs": ([begins("one")], judges("one"), NO_RESULT),
    "judged after an interruption": (cut("one", 1), judges("one"), NO_RESULT),
    "judged after it was taken back": ([*JUDGED, voids("one")], judges("one"), NO_RESULT),
    "another attempt judged": (JUDGED, judges("one", attempt=2), "attempt 2 has no result"),
    "judged again by the same checks": (JUDGED, judges("one", "old"), SAME_CHECKS),
    "judged twice by the corrected checks": ([*JUDGED, judges("one")], judges("one"), SAME_CHECKS),
    "judged again without a judgement": ([begins("one"), ends("one")], judges("one"), SAME_CHECKS),
    "judged again without a reason": (JUDGED, judges("one", reason=" "), NOT_SAID_WHY),
    # More time.
    "no time": ([], extends(0), NO_TIME),
    "less time": ([], extends(-1), NO_TIME),
    "more time without a reason": ([], extends(reason="\n"), NO_TIME),
}

# The evaluator counts the attempts and finds out the cause of a stop. Nobody asks it for others.
ONLY_READ: dict[str, tuple[list[Line], Line, str]] = {
    "the second attempt first": ([], begins("one", 2), "attempt 2 is not the next one"),
    "the same attempt again": (cut("one", 1), begins("one", 1), "attempt 1 is not the next one"),
    "resumed by another cause": (SPENT, resumes(FILES), ANOTHER_CAUSE),
    "resumed by no cause": (SPENT, resumes(""), ANOTHER_CAUSE),
    "resumed by another cause with a blank correction": (SPENT, resumes(FILES, " "), ANOTHER_CAUSE),
    "stopped by another cause": (
        SPENT[:-1],
        {**ends("one", 3, "interrupted", FULL), "stop": FILES},
        NOT_THE_STOP,
    ),
}


def free_texts(lines: Iterable[Line]) -> set[str]:
    """What a program or a person wrote there. The evaluator cannot tell if it is private."""
    fields = ("cause", "correction", "stop", "reason")
    texts = {text for line in lines for text in line.get("causes", [])}
    texts |= {line[name] for line in lines for name in fields if name in line}
    return {text for text in texts if text.strip()}


@pytest.mark.parametrize(
    ("before", "line", "reason"),
    [*REFUSED.values(), *ONLY_READ.values()],
    ids=[*REFUSED, *ONLY_READ],
)
def test_what_the_rules_do_not_allow_is_not_read(
    tmp_path: Path, before: list[Line], line: Line, reason: str
) -> None:
    journal = written(tmp_path, before)
    Executions(journal)  # The evaluator could have written all of it until here.
    journal.append(line)
    record = journal.path.read_bytes()
    for _ in range(2):
        with pytest.raises(JournalError) as refusal:
            Executions(journal)
        told = str(refusal.value)
        assert told.startswith(f"executions.jsonl, line {len(before) + 1}: ")
        assert reason in told
        assert not [text for text in free_texts([*before, line]) if text in told]
    assert journal.path.read_bytes() == record


@pytest.mark.parametrize(("before", "line", "reason"), REFUSED.values(), ids=REFUSED)
def test_what_the_rules_do_not_allow_is_not_done(
    tmp_path: Path, before: list[Line], line: Line, reason: str
) -> None:
    journal = written(tmp_path, before)
    executions = Executions(journal)
    record, was = journal.path.read_bytes(), state(executions)
    with pytest.raises(EvaluationError, match=reason):
        ask(executions, line)
    # Nothing was added to the record, and no result appeared or changed.
    assert journal.path.read_bytes() == record
    assert state(executions) == was == state(Executions(journal))


# ---------- what they allow ----------

ALLOWED: dict[str, tuple[list[Line], list[str], list[Key], str]] = {
    "nothing yet": ([], [], KEYS, ""),
    "concluded": ([begins("one"), ends("one")], ["concluded"], [TWO, THREE, FOUR], ""),
    "interrupted, and run again": (
        [*cut("one", 1), begins("one", 2), ends("one", 2)],
        ["interrupted", "concluded"],
        [TWO, THREE, FOUR],
        "",
    ),
    "interrupted twice, and concluded": (
        [*cut("one", 1, 2), begins("one", 3), ends("one", 3)],
        ["interrupted"] * 2 + ["concluded"],
        [TWO, THREE, FOUR],
        "",
    ),
    "stopped by one key": (SPENT, ["interrupted"] * 3, [TWO, THREE, FOUR], FULL),
    "stopped by three keys": (SPREAD, ["interrupted"] * 3, KEYS, FULL),
    "not stopped by three causes": (CAUSES, ["interrupted"] * 3, [TWO, THREE, FOUR], ""),
    "still stopped after a late result": (
        [begins("four"), *SPENT, ends("four")],
        ["concluded"] + ["interrupted"] * 3,
        [TWO, THREE],
        FULL,
    ),
    "resumed": ([*SPENT, resumes()], ["interrupted"] * 3, [TWO, THREE, FOUR], ""),
    "resumed with the details of the cause": (
        [
            *(line for n in (1, 2, 3) for line in cut("one", n, cause=f"no answer in {n}0.5 s")),
            resumes("no answer in 600 s", "started Ollama again"),
        ],
        ["interrupted"] * 3,
        [TWO, THREE, FOUR],
        "",
    ),
    "resumed after two causes at the same time": (
        [
            *(
                line
                for n in (1, 2, 3)
                for line in (begins("one", n), ends("one", n, "interrupted", f"disk {n}", ZONE))
            ),
            resumes(f"disk *; {ZONE}"),
        ],
        ["interrupted"] * 3,
        [TWO, THREE, FOUR],
        "",
    ),
    "resumed, and the next key runs": (
        [begins("four"), ends("four"), *SPENT, resumes(), begins("two"), ends("two")],
        ["concluded"] + ["interrupted"] * 3 + ["concluded"],
        [THREE],
        "",
    ),
    "resumed, and a key with attempts left runs": (
        [*SPREAD, resumes(), begins("one", 2), ends("one", 2)],
        ["interrupted", "concluded", "interrupted", "interrupted"],
        [TWO, THREE, FOUR],
        "",
    ),
    "resumed, and interrupted twice": (
        [*SPENT, resumes(), *cut("two", 1, 2)],
        ["interrupted"] * 5,
        [TWO, THREE, FOUR],
        "",
    ),
    "resumed, and stopped again": (
        [*SPENT, resumes(), *cut("two", 1, 2, 3)],
        ["interrupted"] * 6,
        [THREE, FOUR],
        FULL,
    ),
    "invalid": (INVALID, ["invalid"], KEYS, "invalid"),
    "invalid, voided and run again": (
        [*INVALID, voids("one"), begins("one", 2), ends("one", 2)],
        ["void", "concluded"],
        [TWO, THREE, FOUR],
        "",
    ),
    "a fourth attempt, because one was voided": (
        [
            *cut("one", 1, 2),
            begins("one", 3),
            ends("one", 3),
            voids("one", 3),
            begins("one", 4),
            ends("one", 4),
        ],
        ["interrupted", "interrupted", "void", "concluded"],
        [TWO, THREE, FOUR],
        "",
    ),
    "stopped and invalid, both corrected": (
        [
            begins("four"),
            *SPENT,
            ends("four", 1, "invalid", DEFECT),
            resumes(),
            voids("four"),
            begins("four", 2),
        ],
        ["void", "running"] + ["interrupted"] * 3,
        [TWO, THREE, FOUR],
        "",
    ),
    "judged again by the corrected checks": (
        [*JUDGED, judges("one"), begins("two")],
        ["concluded", "running"],
        [TWO, THREE, FOUR],
        "",
    ),
    "judged again after another correction": (
        [*JUDGED, judges("one"), judges("one", "newer")],
        ["concluded"],
        [TWO, THREE, FOUR],
        "",
    ),
    "more time, twice": ([*JUDGED, extends(), extends(0.5)], ["concluded"], KEYS[1:], ""),
    "another evaluation goes on": (
        [*SPENT, begins("one", evaluation="e2"), ends("one", evaluation="e2")],
        ["interrupted"] * 3 + ["concluded"],
        [TWO, THREE, FOUR],
        FULL,
    ),
    "another evaluation stops": (
        [
            *cut("one", 1, 2),
            *cut("one", 1, 2, 3, evaluation="e2"),
            begins("one", 3),
            ends("one", 3),
        ],
        ["interrupted"] * 2 + ["concluded"] + ["interrupted"] * 3,
        [TWO, THREE, FOUR],
        "",
    ),
    "another evaluation resumed": (
        [*SPENT, *cut("one", 1, 2, 3, evaluation="e2"), resumes(evaluation="e2")],
        ["interrupted"] * 6,
        [TWO, THREE, FOUR],
        FULL,
    ),
}


@pytest.mark.parametrize(("lines", "states", "pending", "stop"), ALLOWED.values(), ids=ALLOWED)
def test_what_the_rules_allow_is_done_and_read_back_as_it_was(
    tmp_path: Path, lines: list[Line], states: list[str], pending: list[Key], stop: str
) -> None:
    """The evaluator does it, and starts again after each step."""
    journal = Journal(tmp_path / "executions.jsonl")
    executions = Executions(journal)
    for done, line in enumerate(lines, 1):
        ask(executions, line)
        record = journal.path.read_bytes()
        again = Executions(journal)
        assert state(again) == state(executions)
        assert len(list(journal)) == done
        assert journal.path.read_bytes() == record

    # The same lines say the same when somebody else wrote them.
    by_hand = Executions(written(private_folder(tmp_path / "by hand"), lines))
    for found in (executions, by_hand):
        assert [attempt.state for _, attempt in found.all()] == states
        assert found.pending(KEYS) == pending
        stopped = found.stopped("e1") or ""
        assert stop in stopped
        assert bool(stop) == bool(stopped)


def next_lines() -> Iterator[Line]:
    """All that a line may say of a key that ran, of one that did not, and of the evaluations."""
    for case in ("one", "three"):
        for attempt in (1, 2, 3, 4):
            yield begins(case, attempt)
            yield ends(case, attempt)
            yield ends(case, attempt, "interrupted", FULL)
            yield ends(case, attempt, "invalid", DEFECT)
            yield voids(case, attempt)
            yield judges(case, attempt=attempt)
            yield judges(case, "old", attempt)
    for evaluation in ("e1", "e2"):
        yield resumes(evaluation=evaluation)
        yield resumes(FILES, evaluation=evaluation)
        yield resumes(correction=" ", evaluation=evaluation)
    yield extends()
    yield extends(0)


@pytest.mark.parametrize("lines", [case[0] for case in ALLOWED.values()], ids=ALLOWED)
def test_a_line_is_read_if_and_only_if_the_evaluator_writes_it(
    tmp_path: Path, lines: list[Line]
) -> None:
    journal = written(tmp_path, lines)
    record = journal.path.read_bytes()
    for line in next_lines():
        journal.path.write_bytes(record)
        with suppress(EvaluationError):
            ask(Executions(journal), line)
        added = [
            {name: value for name, value in new.items() if name not in ("at", "stop")}
            for new in list(journal)[len(lines) :]
        ]

        journal.path.write_bytes(record)
        journal.append(line)
        try:
            Executions(journal)
        except JournalError:
            assert added != [line], "it was written, and is not read"
        else:
            assert added == [line], "it is read, and would not be written"


# ---------- judging again, and more time ----------


def test_another_judgement_takes_the_place_of_the_first_and_does_not_erase_it(
    tmp_path: Path,
) -> None:
    journal = written(tmp_path, JUDGED)
    Executions(journal).judge(ONE, 1, "it did not accept a tuple", **judged("new", right=True))
    executions = Executions(journal)
    result = executions.result(ONE)
    assert result is not None
    assert (result["success"], result["judgement"]["case"], result["tree"]) == (True, "new", "t")
    # Only the new judgement: when it ended, and what it left, is as it was.
    assert "reason" not in result
    lines = list(journal)
    assert [line["event"] for line in lines] == ["begin", "end", "judge"]
    assert lines[1]["judgement"] == {"case": "old", "right": False}


def test_the_time_of_a_phase_is_the_one_a_person_gave(tmp_path: Path) -> None:
    executions = Executions(Journal(tmp_path / "executions.jsonl"))
    assert executions.more("e1", "F1") == 0
    executions.extend("e1", "F1", 2, "the machine is slower")
    executions.extend("e1", "F1", 0.5, "and slower")
    for record in (executions, Executions(Journal(tmp_path / "executions.jsonl"))):
        assert [record.more("e1", phase) for phase in ("F1", "F2")] == [2.5, 0]
        assert record.more("e2", "F1") == 0


def test_the_hours_of_an_execution_come_from_the_record(tmp_path: Path) -> None:
    def at(line: Line, when: str) -> Line:
        return {**line, "at": f"2026-12-25T{when}+00:00"}

    lines = [
        at(begins("one"), "10:00:00.000"),
        at(ends("one"), "10:30:00.000"),
        at(begins("two"), "10:30:00.000"),
        at(ends("two", 1, "interrupted", "the evaluator stopped before the end"), "20:00:00.000"),
        at(begins("three"), "20:00:00.000"),
    ]
    executions = Executions(written(tmp_path, lines))
    # Nobody knows when the one that was cut ended: the line is of the next start.
    assert [attempt.hours for _, attempt in executions.all()] == [0.5, 0, 0]


# ---------- the evaluator starts with such a record ----------


def test_nothing_runs_with_a_record_that_breaks_the_rules(tmp_path: Path) -> None:
    asked: list[Key] = []

    def execute(key: Key, folder: Path) -> Outcome:
        asked.append(key)
        if key == ONE:
            return Outcome("concluded", (), {"success": False})
        raise OSError(errno.ENOSPC, "No space left on device")

    place = Workplace(tmp_path / "eval")
    with pytest.raises(EvaluationError, match="resume"):
        list(place.run(KEYS, execute))
    place.close()
    assert asked == [ONE, TWO, TWO, TWO]

    # Another execution begins, as if the evaluation had not stopped.
    journal = Journal(place.folder / "executions.jsonl")
    whole = journal.path.read_bytes()
    journal.append(begins("three"))
    record, files = journal.path.read_bytes(), sorted(place.folder.rglob("*"))
    for _ in range(2):
        with pytest.raises(JournalError, match=f"line 9: .*{STOPPED}"):
            Workplace(place.folder)
    assert journal.path.read_bytes() == record
    assert sorted(place.folder.rglob("*")) == files

    # With the good copy back, the result is the same one, and the evaluation is still stopped.
    journal.path.write_bytes(whole)
    executions = Workplace(place.folder).executions
    assert {key: result["success"] for key, result in executions.concluded().items()} == {
        ONE: False
    }
    assert FULL in (executions.stopped("e1") or "")


def test_a_crash_after_it_was_resumed_is_recovered(tmp_path: Path) -> None:
    folder = private_folder(tmp_path / "eval")
    written(folder, [*SPENT, resumes(), begins("two")])

    place = Workplace(folder)
    assert place.recovered == [TWO]
    ran = [key for key, _ in place.run(KEYS, lambda *_: Outcome("concluded"))]
    assert ran == [TWO, THREE, FOUR]
    place.close()

    place = Workplace(folder)
    assert place.recovered == []
    assert place.executions.concluded().keys() == {TWO, THREE, FOUR}
    assert [a.state for a in place.executions.attempts(TWO)] == ["interrupted", "concluded"]


def test_a_resume_that_a_crash_cut_did_not_happen(tmp_path: Path) -> None:
    journal = written(tmp_path, SPENT)
    before = journal.path.read_bytes()
    Executions(journal).resume("e1", "made room on the disk")
    line = journal.path.read_bytes().removeprefix(before)
    for size in (0, 1, len(line) // 2, len(line) - 2):
        journal.path.write_bytes(before + line[:size])
        executions = Executions(journal)
        assert executions.stopped("e1")
        executions.resume("e1", "made room on the disk")
        assert Executions(journal).stopped("e1") is None
