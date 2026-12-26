"""What a model had is known whatever became of the attempt, also when the evaluator died with it
(plan, sections 5.3 and 6.4)."""

import contextlib
import dataclasses
import os
import shutil
import threading
from collections.abc import Callable, Iterator, Mapping
from datetime import datetime
from itertools import product
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
import session_child
from conftest import CONFIRMED, MODEL, Run, made_again
from docgen_eval import __main__ as commands
from docgen_eval import execute, step_trial
from docgen_eval import session as sessions
from docgen_eval.case import load_all
from docgen_eval.evaluation import (
    CUT,
    EvaluationError,
    Executions,
    Key,
    Outcome,
    Workplace,
)
from docgen_eval.facts import Facts
from docgen_eval.fake_ollama import PLAIN, FakeAnswer, FakeModel, FakeOllama
from docgen_eval.frozen import LAST_PHASE, Frozen, close, draw
from docgen_eval.journal import Journal, JournalError
from docgen_eval.publishing import EXECUTIONS, FACTS, go_on
from docgen_eval.report import Report
from docgen_eval.session import Session, SessionError, Setting
from docgen_eval.steps import load_steps
from test_report import CANDIDATES, facts

CASES, CLOSED = load_all(), Frozen.load()
STEPS = load_steps(CASES)
REVIEW = "review-1"
"""The seed of the independent review. It is an example, and nobody chose it for the list of the
repository. It keeps two cases that have steps."""
KEPT = [name for name, one in draw(CASES.values(), REVIEW).items() if one.reserved]
TASK = next(name for name in KEPT if name in CLOSED.development)
STEP = next(name for name, step in STEPS.items() if step.case.id in KEPT)
"""What the list of today lets a real model have, and the one of the review does not."""
SEED = ("draw", "--again", "--seed", REVIEW)

a_task_and_a_step = pytest.mark.parametrize("asked", [TASK, STEP], ids=["a task", "a step"])


def source(asked: str) -> Any:
    """The case that is shown."""
    return STEPS[asked].case if asked in STEPS else CASES[asked]


# ---------- the evaluator that died ----------


def left_by_a_dead_evaluator(folder: Path, asked: str, simulated: bool) -> Path:
    """It is another process, and it is killed while the model has the case. What is known of it
    from then on is what it wrote."""
    died = threading.Event()

    def answers(_: Mapping[str, Any]) -> FakeAnswer:
        died.wait(60)
        return PLAIN

    with FakeOllama(answers, [FakeModel(MODEL)]) as ollama:
        try:
            session_child.killed(folder, asked, ollama.address, ollama.chats, simulated=simulated)
        finally:
            died.set()
        assert session_child.CONTENT.encode() in ollama.chats()[0].body
    return folder


@pytest.fixture(scope="module")
def graves(tmp_path_factory: pytest.TempPathFactory) -> Callable[[str, bool], Path]:
    """Each evaluator dies once, and every test has a copy of what it left."""
    left: dict[tuple[str, bool], Path] = {}

    def grave(asked: str, simulated: bool) -> Path:
        if (asked, simulated) not in left:
            folder = tmp_path_factory.mktemp("dead") / "eval"
            left[asked, simulated] = left_by_a_dead_evaluator(folder, asked, simulated)
        return left[asked, simulated]

    return grave


@pytest.fixture
def dead(graves: Callable[[str, bool], Path], folder: Path) -> Callable[..., None]:
    """Leaves that in the folder of the test, after so many evaluators started there again."""

    def dead(asked: str, *, simulated: bool = False, starts: int = 0) -> None:
        shutil.copytree(graves(asked, simulated), folder)
        for _ in range(starts):
            Workplace(folder).close()

    return dead


def record(folder: Path) -> tuple[Executions, Facts]:
    """As anybody reads it later."""
    return Executions(Journal(folder / EXECUTIONS)), Facts(Journal(folder / FACTS))


def contents(folder: Path) -> dict[Path, bytes]:
    return {path: path.read_bytes() for path in folder.rglob("*") if path.is_file()}


@pytest.fixture
def of_the_review(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> Path:
    """The list of another draw, made in another folder with steps that show nothing it keeps."""
    steps = made_again(monkeypatch)
    monkeypatch.setattr(sessions, "load_steps", lambda *_: steps)
    file = tmp_path / "of-the-review.json"
    close(CASES, steps, REVIEW).write(file)
    return file


def session(folder: Path, frozen: Path) -> Session:
    """Nobody uses the product or the server before the list is checked."""
    nothing: Any = None
    return Session(Setting(folder=folder, product=nothing, server=nothing, frozen=frozen))


@pytest.mark.parametrize("starts", [0, 1, 2])
@a_task_and_a_step
def test_what_the_model_had_is_known_after_the_evaluator_died(
    dead: Callable[..., None], folder: Path, of_the_review: Path, asked: str, starts: int
) -> None:
    dead(asked, starts=starts)
    executions, facts = record(folder)
    [(key, attempt)] = executions.all()
    ended = ("interrupted", [CUT]) if starts else ("running", [])
    assert (attempt.state, attempt.causes) == ended
    had = list(facts.of_real_models(executions))
    assert had == [(key, attempt)]
    assert Frozen.load(of_the_review).shown(had) == had
    # The list that it had says that a real model may have this case.
    assert CLOSED.shown(had) == []


@pytest.mark.parametrize("simulated", [False, True])
@a_task_and_a_step
def test_it_was_written_before_the_model_had_the_case(
    dead: Callable[..., None], folder: Path, asked: str, simulated: bool
) -> None:
    """And no more than what is needed to know it: the record is published."""
    dead(asked, simulated=simulated)
    [line] = Journal(folder / EXECUTIONS)
    [known] = Journal(folder / FACTS)
    assert (line.pop("event"), line.pop("attempt")) == ("begin", 1)
    assert datetime.fromisoformat(line.pop("at")) >= datetime.fromisoformat(known["at"])
    assert line.pop("key").keys() == {f.name for f in dataclasses.fields(Key)}
    assert line == {
        "facts": known["id"],
        "simulated": simulated,
        "source": source(asked).id,
        "asked": source(asked).asked_sha256,
    }


@pytest.mark.parametrize("starts", [0, 1])
@a_task_and_a_step
def test_nobody_draws_after_an_evaluator_died_with_a_case(
    run: Run,
    dead: Callable[..., None],
    frozen: Path,
    monkeypatch: pytest.MonkeyPatch,
    asked: str,
    starts: int,
) -> None:
    """There is no result, and there never was one. The steps were made again, as the way out of
    another draw says, so nothing else is wrong with this one."""
    made_again(monkeypatch)
    dead(asked, starts=starts)
    before = contents(frozen.parent)
    status, said, error = run(*SEED)
    assert (status, said) == (1, ""), "a case that a real model had is reserved now"
    assert "executions with a real model: 1" in error
    assert not [name for name in (*KEPT, asked) if name in error]
    assert contents(frozen.parent) == before


@a_task_and_a_step
def test_who_died_with_a_simulated_model_does_not_stop_the_draw(
    run: Run,
    dead: Callable[..., None],
    frozen: Path,
    monkeypatch: pytest.MonkeyPatch,
    asked: str,
) -> None:
    made_again(monkeypatch)
    dead(asked, simulated=True, starts=1)
    assert run(*SEED)[0] == 0
    assert Frozen.load(frozen).seed == REVIEW


@pytest.mark.parametrize(
    "elsewhere", [["--simulated"], ["--folder"], ["--simulated", "--folder"]], ids=" ".join
)
@pytest.mark.usefixtures("run")
def test_who_draws_elsewhere_looks_at_the_real_ones_too(
    dead: Callable[..., None],
    folder: Path,
    frozen: Path,
    monkeypatch: pytest.MonkeyPatch,
    capsys: pytest.CaptureFixture[str],
    elsewhere: list[str],
) -> None:
    """Each evaluation has its folder, and the list is the same for all of them."""
    made_again(monkeypatch)
    monkeypatch.setattr(commands, "FOLDER", folder)
    if elsewhere[-1] == "--folder":
        elsewhere = [*elsewhere, str(folder.with_name("elsewhere"))]
    dead(TASK)
    before = frozen.read_bytes()
    assert commands.main([*elsewhere, *SEED]) == 1
    assert "executions with a real model: 1" in capsys.readouterr().err
    assert frozen.read_bytes() == before
    # Nothing else was wrong with it.
    shutil.rmtree(folder)
    assert commands.main([*elsewhere, *SEED]) == 0


@a_task_and_a_step
def test_a_list_of_another_folder_does_not_go_with_what_the_model_had(
    dead: Callable[..., None], folder: Path, of_the_review: Path, asked: str
) -> None:
    dead(asked)
    with (
        pytest.raises(SessionError, match="these results do not go together") as said,
        session(folder, of_the_review),
    ):
        pass
    assert "executions with a real model: 1" in str(said.value)
    assert not [name for name in KEPT if name in str(said.value)]


def test_the_time_of_who_died_still_counts(dead: Callable[..., None], folder: Path) -> None:
    dead(TASK)
    [line] = Journal(folder / EXECUTIONS)
    [sign] = folder.glob("attempts/*/1/alive")
    until = datetime.fromisoformat(line["at"]).timestamp() + 90 * 60
    os.utime(sign, (until, until))
    Workplace(folder).close()
    [(_, attempt)] = record(folder)[0].all()
    assert attempt.hours == pytest.approx(1.5, abs=1e-3)


# ---------- the attempt that broke ----------


@pytest.fixture
def ollama() -> Iterator[FakeOllama]:
    with FakeOllama(lambda _: PLAIN, [FakeModel(MODEL)]) as ollama:
        yield ollama


@pytest.fixture
def real(folder: Path, ollama: FakeOllama) -> Iterator[Session]:
    """A session with the fake model, that takes it for a real one."""
    session = session_child.opened(folder, ollama.address, simulated=False)
    yield session
    session.workplace.close()


@pytest.mark.parametrize("voided", [False, True])
@pytest.mark.parametrize(
    ("error", "state"),
    [(ConnectionResetError(), "interrupted"), (KeyError("answer"), "invalid")],
    ids=["of the machine", "of the evaluator"],
)
@a_task_and_a_step
def test_what_broke_after_the_model_had_the_case_had_it(
    run: Run,
    real: Session,
    ollama: FakeOllama,
    frozen: Path,
    folder: Path,
    of_the_review: Path,
    asked: str,
    error: Exception,
    state: str,
    voided: bool,
) -> None:
    """An exception takes with it all that the trial knew. Whether there is a result, or whether
    somebody takes the attempt back, does not change what the model saw."""

    def breaks() -> Outcome:
        raise error

    [(key, outcome)] = [next(session_child.run(real, asked, breaks))]
    assert (outcome.state, len(ollama.chats())) == (state, 1)
    if voided and state == "invalid":
        real.workplace.executions.void([key], "a defect of the evaluator")
    real.workplace.close()

    executions, facts = record(folder)
    assert not executions.concluded()
    [attempt] = executions.attempts(key)
    assert Frozen.load(of_the_review).shown(facts.of_real_models(executions)) == [(key, attempt)]
    before = frozen.read_bytes()
    status, _, said = run(*SEED)
    assert (status, frozen.read_bytes()) == (1, before)
    assert "executions with a real model: 1" in said


# ---------- the disk that fails ----------


@pytest.mark.parametrize("fails", ["write", "fsync"])
@a_task_and_a_step
def test_what_cannot_be_written_down_is_not_shown(
    real: Session,
    ollama: FakeOllama,
    monkeypatch: pytest.MonkeyPatch,
    asked: str,
    fails: str,
) -> None:
    shown = session_child.run(real, asked)  # the facts are there, and the attempt did not begin
    asked_until_now = len(ollama.received)

    def full(*_: Any) -> int:
        raise OSError(28, "No space left on device")

    monkeypatch.setattr(os, fails, full)
    with pytest.raises(OSError, match="No space left"):
        next(shown)
    monkeypatch.undo()
    assert len(ollama.received) == asked_until_now
    assert ollama.chats() == []


def test_without_its_facts_no_execution_begins(
    real: Session, folder: Path, ollama: FakeOllama, monkeypatch: pytest.MonkeyPatch
) -> None:
    def full(*_: Any) -> int:
        raise OSError(28, "No space left on device")

    monkeypatch.setattr(os, "fsync", full)
    with pytest.raises(OSError, match="No space left"):
        session_child.run(real, TASK)
    monkeypatch.undo()
    assert not (folder / EXECUTIONS).exists()
    assert ollama.chats() == []


# ---------- what the record does not say ----------

AT = "2026-12-26T10:00:00.000+00:00"


def key_of(asked: str, of: str = "baseline") -> dict[str, Any]:
    return dataclasses.asdict(Key("e1", of, "a model", asked, 1))  # type: ignore[arg-type]


def begin(asked: str, /, **about: Any) -> dict[str, Any]:
    return {"event": "begin", "at": AT, "key": key_of(asked), "attempt": 1, **about}


def end(asked: str, state: str, /, *causes: str, **about: Any) -> dict[str, Any]:
    line = {"event": "end", "at": AT, "key": key_of(asked), "attempt": 1}
    return {**line, "state": state, "causes": list(causes), **about}


def write(folder: Path, *lines: Mapping[str, Any]) -> None:
    """A record as it may be found, whoever wrote it."""
    folder.mkdir(exist_ok=True)
    journal = Journal(folder / EXECUTIONS)
    for line in lines:
        journal.append(line)


def facts_of(folder: Path, simulated: bool) -> str:
    folder.mkdir(exist_ok=True)
    return Facts(Journal(folder / FACTS)).add({"provider": {"simulated": simulated}})


@pytest.mark.parametrize(
    "ended",
    [
        (),
        ("interrupted", CUT),
        ("interrupted", "infrastructure: OSError"),
        ("invalid", "evaluator: KeyError"),
    ],
    ids=["running", "cut", "interrupted", "invalid"],
)
@a_task_and_a_step
def test_an_old_record_that_does_not_say_which_model_it_had_stops_the_draw(
    run: Run, folder: Path, frozen: Path, asked: str, ended: tuple[str, ...]
) -> None:
    """Before this was written down, only the end said it. Nobody guesses that it was simulated."""
    write(folder, begin(asked), *([end(asked, *ended)] if ended else []))
    before = contents(frozen.parent)
    executions, facts = record(folder)
    assert [key.case for key, _ in facts.of_real_models(executions)] == [asked]
    status, _, error = run("draw", "--again")
    assert (status, contents(frozen.parent)) == (1, before | {folder / "lock": b""})
    assert "executions whose model nobody knows: 1" in error
    assert "with a real model" not in error


def test_an_old_step_that_does_not_say_its_case_may_have_shown_any(
    folder: Path, of_the_review: Path
) -> None:
    """The step may have been made again since then, of another case."""
    real = facts_of(folder, simulated=False)
    write(folder, begin(STEP), end(STEP, "interrupted", CUT))
    for frozen in (CLOSED, Frozen.load(of_the_review)):
        executions, facts = record(folder)
        assert len(frozen.shown(facts.of_real_models(executions))) == 1
    write(
        folder,
        {**begin(STEP), "attempt": 2},
        {
            **end(STEP, "interrupted", "provider: cut", facts=real, source=source(STEP).id),
            "attempt": 2,
        },
    )
    executions, facts = record(folder)
    # The second one does say it, and is believed.
    assert len(CLOSED.shown(facts.of_real_models(executions))) == 1
    assert len(Frozen.load(of_the_review).shown(facts.of_real_models(executions))) == 2


@pytest.mark.parametrize("simulated", [True, False])
@a_task_and_a_step
def test_an_old_record_that_says_it_is_read_as_before(
    run: Run, folder: Path, frozen: Path, asked: str, simulated: bool
) -> None:
    about = {"facts": facts_of(folder, simulated), "source": source(asked).id}
    write(folder, begin(asked), end(asked, "concluded", success=True, **about))
    before = (folder / EXECUTIONS).read_bytes()
    assert run("draw", "--again")[0] == (0 if simulated else 1)
    assert (folder / EXECUTIONS).read_bytes() == before


def what(asked: str, facts: str, *, simulated: bool) -> dict[str, Any]:
    """What the line of the beginning says of it."""
    case = source(asked)
    return {"facts": facts, "simulated": simulated, "source": case.id, "asked": case.asked_sha256}


@pytest.mark.parametrize(
    ("says", "known", "expected"),
    [
        (True, True, None),
        (True, None, "whose model nobody knows"),
        (True, False, "with a real model"),
        (False, True, "with a real model"),
        (False, None, "with a real model"),
        (False, False, "with a real model"),
    ],
)
@pytest.mark.usefixtures("frozen")
def test_only_what_the_line_and_its_facts_say_was_simulated_was(
    run: Run, folder: Path, says: bool, known: bool | None, expected: str | None
) -> None:
    """Facts that are lost say nothing, and what does not agree is taken for the worst."""
    name = "0" * 64 if known is None else facts_of(folder, known)
    write(folder, begin(TASK, **what(TASK, name, simulated=says)))
    status, _, error = run("draw", "--again")
    assert status == (1 if expected else 0), error
    assert expected is None or f"executions {expected}: 1" in error


def test_a_record_that_lost_its_lines_gives_no_draw(
    run: Run, dead: Callable[..., None], folder: Path, frozen: Path
) -> None:
    """What the models had is in the folder, and nothing says it any more."""
    dead(TASK)
    (folder / EXECUTIONS).unlink()
    before = frozen.read_bytes()
    status, _, error = run("draw", "--again")
    assert (status, frozen.read_bytes()) == (1, before)
    assert "the record of the executions lost the lines of attempts/" in error


def test_nobody_draws_while_an_evaluator_works(run: Run, folder: Path, frozen: Path) -> None:
    """It may show a case at any moment, with the list that it already read."""
    before = frozen.read_bytes()
    with contextlib.closing(Workplace(folder)):
        status, _, error = run("draw", "--again")
    assert (status, error) == (1, "error: another evaluator is using this folder\n")
    assert frozen.read_bytes() == before


@pytest.mark.parametrize("elsewhere", [False, True], ids=["before the lock", "from elsewhere"])
@a_task_and_a_step
def test_a_session_shows_nothing_by_a_list_that_changed(
    ollama: FakeOllama,
    run: Run,
    folder: Path,
    frozen: Path,
    monkeypatch: pytest.MonkeyPatch,
    asked: str,
    elsewhere: bool,
) -> None:
    """The draw saw nobody at work: the session had read the list and its folder was not in use
    yet, or it works in a folder that no draw looks at."""
    made_again(monkeypatch)

    def draws() -> None:
        assert run(*SEED)[0] == 0

    place = folder.with_name("elsewhere") if elsewhere else folder
    meanwhile = None if elsewhere else draws
    session = session_child.opened(
        place, ollama.address, simulated=False, frozen=frozen, meanwhile=meanwhile
    )
    with contextlib.closing(session.workplace):
        if elsewhere:
            draws()
        with pytest.raises(SessionError, match="the list of the cases changed"):
            next(session_child.run(session, asked))
        assert not ollama.chats()
        assert not list(session.workplace.executions.all())


# ---------- the same case with another name ----------


@a_task_and_a_step
def test_a_case_that_changed_its_name_is_still_the_one_that_was_shown(
    dead: Callable[..., None], folder: Path, asked: str
) -> None:
    dead(asked, starts=1)
    kept = source(asked).id
    renamed = {
        ("another-name" if name == kept else name): one
        for name, one in draw(CASES.values(), REVIEW).items()
    }
    executions, facts = record(folder)
    frozen = Frozen(REVIEW, renamed, {})
    assert frozen.shown(facts.of_real_models(executions)) == list(executions.all())


# ---------- the evidence itself ----------


@pytest.mark.parametrize("missing", ["facts", "simulated", "source", "asked"])
def test_the_beginning_says_all_of_it_or_is_an_old_one(folder: Path, missing: str) -> None:
    whole = what(TASK, "f" * 64, simulated=False)
    write(folder, begin(TASK, **{name: whole[name] for name in whole if name != missing}))
    before = (folder / EXECUTIONS).read_bytes()
    with pytest.raises(JournalError, match="line 1: it does not say what is shown"):
        record(folder)
    assert (folder / EXECUTIONS).read_bytes() == before


@pytest.mark.parametrize(
    "wrong", [{"facts": None}, {"simulated": "no"}, {"source": 1}, {"asked": None}], ids=str
)
def test_what_the_beginning_says_has_its_type(folder: Path, wrong: dict[str, Any]) -> None:
    """``"no"`` would be true for whoever asks whether it was simulated."""
    write(folder, begin(TASK, **{**what(TASK, "f" * 64, simulated=False), **wrong}))
    with pytest.raises(JournalError, match="line 1: it does not say what is shown"):
        record(folder)


CHANGES = [{"facts": "0" * 64}, {"simulated": True}, {"source": "another"}, {"asked": "0" * 64}]


@pytest.mark.parametrize(
    ("event", "other"),
    # Whether anything was shown is only known when the attempt ends.
    [*product(("end", "judge"), CHANGES), ("judge", {"shown": False})],
    ids=lambda one: one if isinstance(one, str) else next(iter(one)),
)
def test_a_later_line_does_not_change_what_was_shown(
    folder: Path, event: str, other: dict[str, Any]
) -> None:
    """Neither when it is written nor when it is read. The first word is the one that was there
    before the model."""
    known = facts_of(folder, simulated=False)
    judged = {"judgement": {"case": "a" * 64, "right": True}, **CONFIRMED}
    concluded = end(TASK, "concluded", success=True, facts=known, source=TASK, **judged)
    again = {"event": "judge", "at": AT, "key": key_of(TASK), "attempt": 1, "reason": "x"}
    again["judgement"] = {"case": "b" * 64, "right": False}
    write(folder, begin(TASK, **what(TASK, known, simulated=False)))
    if event == "end":
        lies = {**concluded, **other}
    else:
        write(folder, concluded)
        lies = {**again, **other}
    executions, _ = record(folder)
    [(key, attempt)] = executions.all()
    before = (folder / EXECUTIONS).read_bytes()
    says = {
        "end": lambda: executions.end(key, 1, "concluded", success=True, **CONFIRMED, **other),
        "judge": lambda: executions.judge(key, 1, "x", judgement=again["judgement"], **other),
    }
    with pytest.raises(EvaluationError, match="attempt 1 showed something else"):
        says[event]()
    assert (folder / EXECUTIONS).read_bytes() == before
    assert attempt.state == ("running" if event == "end" else "concluded")
    write(folder, lies)
    with pytest.raises(JournalError, match=f"line {2 if event == 'end' else 3}: "):
        record(folder)


def test_what_was_changed_in_the_beginning_is_seen(dead: Callable[..., None], folder: Path) -> None:
    dead(TASK, starts=1)
    file = folder / EXECUTIONS
    whole = file.read_bytes()
    assert whole.count(b'"simulated": false') == 1
    file.write_bytes(whole.replace(b'"simulated": false', b'"simulated": true '))
    with pytest.raises(JournalError, match="is not as it was written, from line 1 on"):
        Workplace(folder)


# ---------- the attempt that ended before it ----------


@pytest.fixture
def without_zones(monkeypatch: pytest.MonkeyPatch) -> Callable[..., None]:
    """The trials are the ones of the evaluator, and nothing of the product runs."""

    def without_zones(*problems: str, error: Exception | None = None) -> None:
        def set_up() -> dict[str, Any]:
            if error:
                raise error
            return {}

        stage = SimpleNamespace(set_up=set_up, unexpected=lambda _: [*problems])
        for module, name in ((execute, "Stage"), (step_trial, "EngineRoom")):
            monkeypatch.setattr(module, name, lambda *_: contextlib.nullcontext(stage))

    return without_zones


@a_task_and_a_step
def test_a_model_that_does_not_load_had_nothing(
    without_zones: Callable[..., None], folder: Path, of_the_review: Path, asked: str
) -> None:
    """Neither the first time, which is an interruption, nor the second, which is a result."""
    without_zones()
    with FakeOllama(lambda _: PLAIN, [FakeModel(MODEL, fits=False)]) as ollama:
        real = session_child.opened(folder, ollama.address, simulated=False)
        key = Key("e1", "baseline", real.configuration(MODEL), asked, 1)
        ends = [outcome.state for _, outcome in real.run([key])]
        real.workplace.close()
        assert ollama.chats() == []
    assert ends == ["interrupted", "concluded"]
    executions, facts = record(folder)
    had = list(facts.of_real_models(executions))
    assert [attempt.end.get("shown") for _, attempt in had] == [False, False]
    assert Frozen.load(of_the_review).shown(had) == []


@pytest.mark.parametrize(
    ("problems", "error", "state", "seen"),
    [
        (("initial state: notes",), None, "invalid", 0),
        ((), ConnectionResetError(), "interrupted", 1),
        ((), KeyError("notes"), "invalid", 1),
    ],
    ids=["another state", "of the machine", "of the evaluator"],
)
def test_only_who_saw_that_nothing_was_shown_says_so(
    without_zones: Callable[..., None],
    real: Session,
    folder: Path,
    of_the_review: Path,
    problems: tuple[str, ...],
    error: Exception | None,
    state: str,
    seen: int,
) -> None:
    """What breaks says nothing, so it is taken for the worst, although no model had the case."""
    without_zones(*problems, error=error)
    key = Key("e1", "baseline", real.configuration(MODEL), TASK, 1)
    [_, outcome] = next(real.run([key]))
    assert outcome.state == state
    executions, facts = record(folder)
    assert len(Frozen.load(of_the_review).shown(facts.of_real_models(executions))) == seen


def test_who_ended_before_the_model_had_anything_showed_nothing(
    run: Run, folder: Path, frozen: Path, of_the_review: Path
) -> None:
    """Only the record can say so. The list still waits for nobody: it is closed before the first
    real model, whatever that one did (plan, 5.3)."""
    known = facts_of(folder, simulated=False)
    about = {"facts": known, "shown": False}
    write(
        folder,
        begin(TASK, **what(TASK, known, simulated=False)),
        end(TASK, "interrupted", "hardware: the model does not load", **about),
    )
    executions, facts = record(folder)
    assert Frozen.load(of_the_review).shown(facts.of_real_models(executions)) == []
    before = frozen.read_bytes()
    status, _, error = run("draw", "--again")
    assert (status, frozen.read_bytes()) == (1, before)
    assert "executions with a real model: 1" in error


@pytest.mark.parametrize(
    "said", [{"shown": True}, {"shown": None}, {"firstRequest": "a" * 64}, {"calls": [{}]}], ids=str
)
def test_who_showed_nothing_was_asked_nothing(folder: Path, said: dict[str, Any]) -> None:
    known = facts_of(folder, simulated=False)
    about = {"facts": known, "shown": False, **said}
    write(
        folder,
        begin(TASK, **what(TASK, known, simulated=False)),
        end(TASK, "interrupted", "hardware: the model does not load", **about),
    )
    with pytest.raises(JournalError, match="line 2: "):
        record(folder)


def test_the_last_phase_may_have_what_is_reserved(folder: Path) -> None:
    """The end of the evaluation opens these cases, and that is no accident."""
    kept = CLOSED.reserved[0]
    known = facts_of(folder, simulated=False)
    line = begin(kept, **what(kept, known, simulated=False))
    write(folder, {**line, "key": key_of(kept, LAST_PHASE)})
    executions, facts = record(folder)
    had = list(facts.of_real_models(executions))
    assert (len(had), CLOSED.shown(had)) == (1, [])


# ---------- in another folder, and in the page ----------


@a_task_and_a_step
def test_the_next_folder_knows_what_the_model_had(
    dead: Callable[..., None], folder: Path, tmp_path: Path, of_the_review: Path, asked: str
) -> None:
    """Only the records go to the repository, and the next session begins from them."""
    dead(asked, starts=1)
    another = tmp_path / "another"
    assert go_on(another, results=folder)
    executions, known = record(another)
    had = list(known.of_real_models(executions))
    assert [key.case for key, _ in Frozen.load(of_the_review).shown(had)] == [asked]


def page(folder: Path) -> str:
    executions, known = record(folder)
    return Report(executions, known, "e1", CLOSED, CANDIDATES).page()


ENDS = {
    "running": (),
    "cut": ("interrupted", CUT),
    "invalid": ("invalid", "evaluator: KeyError"),
}


@pytest.mark.parametrize("ended", ENDS.values(), ids=ENDS)
@pytest.mark.parametrize("asked", [CLOSED.reserved[0], STEP], ids=["a task", "a step"])
def test_the_page_counts_what_was_shown_without_a_result(
    folder: Path, asked: str, ended: tuple[str, ...]
) -> None:
    """And it does not say which case it was."""
    folder.mkdir()
    kept = CASES[CLOSED.reserved[0]]
    about = {"source": kept.id, "asked": kept.asked_sha256, "simulated": False}
    about["facts"] = Facts(Journal(folder / FACTS)).add(facts("good:4b"))
    write(folder, begin(asked, **about), *([end(asked, *ended)] if ended else []))
    said = page(folder)
    assert "; **1 já abertos** |" in said
    assert "direto ou por um passo tirado dele: **1**. Entre elas, sem resultado: **1**." in said
    assert "que podem ter mostrado" not in said
    assert not [name for name in CLOSED.reserved if name in said]


def test_the_page_says_what_nobody_knows(folder: Path) -> None:
    """Old attempts that were cut: of one nobody knows the model, and of the other nobody knows
    the case either."""
    kept = CLOSED.reserved[0]
    for asked in (kept, STEP):
        write(folder, begin(asked), end(asked, "interrupted", CUT))
    said = page(folder)
    assert "; **1 já abertos, e talvez outros** |" in said
    assert "ou qual foi o caso: **2**." in said
    assert "Execuções com modelo real que mostraram" not in said


@pytest.mark.parametrize("why", ["simulated", "before the task began"])
def test_the_page_does_not_count_what_nobody_saw(folder: Path, why: str) -> None:
    folder.mkdir()
    kept, simulated = CLOSED.reserved[0], why == "simulated"
    known = Facts(Journal(folder / FACTS)).add(facts("good:4b", simulated=simulated))
    lost = {} if simulated else {"shown": False}
    write(
        folder,
        begin(kept, **what(kept, known, simulated=simulated)),
        end(kept, "interrupted", "hardware: the model does not load", facts=known, **lost),
    )
    said = page(folder)
    assert "; nenhum rodou com modelo real |" in said
    assert "Resultados que não valem" not in said
