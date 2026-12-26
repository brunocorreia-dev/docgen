"""A result is of a model only if somebody saw that it was that one who answered.

Ollama finds a model by its name, and no answer of it says which one it was. What nobody could
confirm is not a result, and it is no failure of the model either (plan, sections 6.4 and 10.7).
"""

import dataclasses
import hashlib
import json
from collections.abc import Callable, Iterator, Mapping
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import pytest
import session_child
from conftest import MODEL
from docgen_eval import evaluation, phases, witness
from docgen_eval import provider as providers
from docgen_eval.case import load_all
from docgen_eval.evaluation import Attempt, EvaluationError, Key, Outcome
from docgen_eval.execute import by_hardware
from docgen_eval.fake_ollama import PLAIN, FakeAnswer, FakeModel, FakeOllama
from docgen_eval.frozen import Frozen
from docgen_eval.httpd import Client, cut
from docgen_eval.phases import Candidates, PhaseError
from docgen_eval.provider import OUT_OF_MEMORY, NotLoadedError
from docgen_eval.report import Report
from docgen_eval.session import Session
from docgen_eval.steps import load_steps
from test_configurations import Record, about, every, sections
from test_phase_time import Clock
from test_report import task

CASES, CLOSED = load_all(), Frozen.load()
STEPS = load_steps(CASES)
TASK, STEP = CLOSED.development[0], next(iter(STEPS))

OURS, THEIRS = (hashlib.sha256(name).hexdigest() for name in (b"ours", b"theirs"))
ALIKE = OURS[:12] + THEIRS[12:]
"""Another model, whose digest begins as the one of ours."""

NAME = "model: its name is now of another one"
LOADED = "model: the one that is loaded is another one"
NOBODY = "provider: the model was not confirmed"
NOT_LISTED = "provider: the model is not in its list"
INCOMPLETE = "provider: an incomplete answer about the model"
SILENT = "provider: no answer about the model"
NOT_THERE = "provider: the model is not loaded"
AGAIN = "provider: the name of the model was written again"

TAGS, PS = "GET /api/tags", "GET /api/ps"
type Says = Callable[[Client], None]


class Ollama(FakeOllama):
    """The fake one, where things happen while it works."""

    def __init__(self) -> None:
        super().__init__(self._answer, [FakeModel(MODEL, digest=OURS)])
        self.says: dict[str, Says] = {}
        """What it answers to a route, instead of the truth."""
        self.asked: list[str] = []
        """The routes, also the ones that did not get the truth."""
        self.meanwhile: Callable[[Ollama], None] = lambda _: None
        """What happens while the model answers."""
        self.loads_as: Mapping[str, Any] = {}
        """What was different in the model at the moment that it was loaded."""

    def _answer(self, _: Mapping[str, Any]) -> FakeAnswer:
        self.meanwhile(self)
        return PLAIN

    def _load(self, model: FakeModel, window: int) -> bool:
        return super()._load(dataclasses.replace(model, **self.loads_as), window)

    def serve(self, client: Client) -> None:
        self.asked.append(client.route)
        self.says.get(client.route, super().serve)(client)


# ---------- what may happen to a model ----------

type Happens = Callable[[Ollama], None]


def nothing(_: Ollama) -> None:
    pass


def moves(digest: str = THEIRS, **others: Any) -> Happens:
    """Somebody pulls a model again, and its name is now of another one."""

    def move(ollama: Ollama) -> None:
        ollama.models[MODEL] = dataclasses.replace(ollama.models[MODEL], digest=digest, **others)

    return move


def removed(ollama: Ollama) -> None:
    ollama.models.clear()


def says(route: str, answer: Any, status: int = 200) -> Happens:
    """It answers that to a route from now on."""
    return lambda ollama: ollama.says.update({route: lambda c: c.answer_json(status, answer)})


def silent(ollama: Ollama) -> None:
    """It hangs up on whoever asks which models there are."""
    ollama.says |= dict.fromkeys((TAGS, PS), lambda client: cut(client.connection))


@pytest.fixture
def ollama() -> Iterator[Ollama]:
    with Ollama() as ollama:
        yield ollama


@pytest.fixture
def session(tmp_path: Path, ollama: Ollama, monkeypatch: pytest.MonkeyPatch) -> Iterator[Session]:
    """It takes the fake model for a real one, so whatever is protected is protected here."""
    monkeypatch.setattr(providers, "UNLOAD_SECONDS", 1.0)
    monkeypatch.setattr(witness, "PAUSE", 0.0)
    session = session_child.opened(tmp_path / "eval", ollama.address, simulated=False)
    yield session
    session.workplace.close()


def attempt_of(session: Session) -> Attempt:
    """The only one of the record, as anybody reads it later."""
    [(_, attempt)] = session.workplace.executions.all()
    return attempt


def ended(state: str = "concluded", *causes: str, **result: Any) -> Outcome:
    return Outcome(state, causes, result)  # type: ignore[arg-type]


RIGHT, WRONG = ended(success=True), ended(success=False, origin="model")

right_or_wrong = pytest.mark.parametrize("end", [RIGHT, WRONG], ids=["right", "wrong"])
a_task_or_a_step = pytest.mark.parametrize("asked", [TASK, STEP], ids=["task", "step"])
each_line = pytest.mark.parametrize("controlled", [False, True], ids=["observed", "controlled"])


# ---------- after the answer ----------


@right_or_wrong
@each_line
@a_task_or_a_step
def test_the_model_of_the_configuration_has_its_result(
    session: Session, asked: str, controlled: bool, end: Outcome
) -> None:
    [(_, outcome)] = session_child.run(session, asked, lambda: end, controlled=controlled)
    assert (outcome.state, outcome.causes) == ("concluded", ())
    assert outcome.result["success"] is end.result["success"]


UNKNOWN: dict[str, tuple[Happens, str]] = {
    "removed": (removed, NOT_LISTED),
    "silent": (silent, SILENT),
    "busy": (says(TAGS, {"error": "server busy"}, 503), SILENT),
    "no list": (says(TAGS, {}), INCOMPLETE),
    "a part of the digest": (
        says(TAGS, {"models": [{"name": MODEL, "digest": OURS[:12], "modified_at": "x"}]}),
        INCOMPLETE,
    ),
    "a loaded one that nobody knows": (says(PS, {"models": [{"name": MODEL}]}), INCOMPLETE),
}
"""What may happen when nobody knows which model it is, and what is said of it. That Ollama left it
out of the list does not prove that it was removed, and an answer with less than always does not
say that it is another one."""

nobody_knows = pytest.mark.parametrize(("happens", "why"), UNKNOWN.values(), ids=UNKNOWN)


@right_or_wrong
@nobody_knows
def test_what_nobody_could_confirm_is_no_result(
    session: Session, ollama: Ollama, end: Outcome, happens: Happens, why: str
) -> None:
    """It would have been one, a success or a failure. It may run again, because nothing says that
    it was another model."""

    def then() -> Outcome:
        happens(ollama)
        return end

    [key, outcome] = next(session_child.run(session, TASK, then))
    assert (outcome.state, outcome.causes) == ("interrupted", (NOBODY, why))
    executions = session.workplace.executions
    assert (executions.concluded(), executions.pending([key])) == ({}, [key])
    assert "success" not in attempt_of(session).end


@each_line
@a_task_or_a_step
def test_every_execution_is_confirmed_the_same_way(
    session: Session, ollama: Ollama, asked: str, controlled: bool
) -> None:
    states = []
    for happens in (removed, moves()):

        def then(happens: Happens = happens) -> Outcome:
            happens(ollama)
            return RIGHT

        ollama.models[MODEL] = FakeModel(MODEL, digest=OURS)
        [_, outcome] = next(session_child.run(session, asked, then, controlled=controlled))
        states.append(outcome.state)
    assert states == ["interrupted", "invalid"]


@pytest.mark.parametrize("digest", [THEIRS, ALIKE], ids=["another", "one that begins alike"])
@right_or_wrong
def test_a_name_that_is_of_another_model_makes_it_invalid(
    session: Session, ollama: Ollama, end: Outcome, digest: str
) -> None:
    """It is not run again until somebody looks at it, and it is a result of neither of them."""

    def then() -> Outcome:
        moves(digest)(ollama)
        return end

    [(key, outcome)] = session_child.run(session, TASK, then)
    assert (outcome.state, outcome.causes) == ("invalid", (NAME,))
    assert "success" not in attempt_of(session).end
    session._names.clear()  # as in another session
    assert session.configuration(MODEL) != key.configuration
    assert not session.workplace.executions.concluded()


# ---------- before the model has anything ----------


@pytest.mark.parametrize(
    ("happens", "state", "causes"),
    [
        *((happens, "interrupted", (NOBODY, why)) for happens, why in UNKNOWN.values()),
        *((moves(digest), "invalid", (NAME,)) for digest in (THEIRS, ALIKE)),
    ],
    ids=[*UNKNOWN, "another", "one that begins alike"],
)
@a_task_or_a_step
def test_a_model_that_nobody_confirmed_does_not_get_the_case(
    session: Session,
    ollama: Ollama,
    asked: str,
    happens: Happens,
    state: str,
    causes: tuple[str, ...],
) -> None:
    """The configuration was made, and then something happens before the model is loaded."""
    shown = session_child.run(session, asked)
    happens(ollama)
    [_, outcome] = next(shown)
    assert ollama.chats() == []
    assert (outcome.state, outcome.causes) == (state, causes)
    assert outcome.result["shown"] is False


@a_task_or_a_step
def test_the_name_does_not_say_which_model_is_loaded(
    session: Session, ollama: Ollama, asked: str
) -> None:
    """The name was of another model only while Ollama loaded it. The list never shows it."""
    ollama.loads_as = {"digest": THEIRS}
    [(_, outcome)] = session_child.run(session, asked)
    assert ollama.models[MODEL].digest == OURS
    assert ollama.chats() == []
    assert (outcome.state, outcome.causes) == ("invalid", (LOADED,))


# ---------- while it works ----------


@pytest.mark.parametrize("weights", [None, "the same"], ids=["other weights", "the same weights"])
def test_a_name_that_moves_while_the_model_answers_is_seen(
    session: Session, ollama: Ollama, weights: str | None
) -> None:
    """With the same weights Ollama does not load anything, so what is loaded has the digest of
    before and answers with the template of now. Only the name says it."""
    ollama.models[MODEL] = FakeModel(MODEL, digest=OURS, weights=weights)
    ollama.meanwhile = moves()
    [(_, outcome)] = session_child.run(session, TASK)
    assert (outcome.state, outcome.causes) == ("invalid", (NAME,))


def test_a_model_that_was_there_for_a_moment_is_seen(session: Session, ollama: Ollama) -> None:
    """It answered something, and then its name was put back exactly as it was. The list of the
    models says that nothing happened, and it is still in the memory."""

    def then() -> Outcome:
        ours = ollama.models[MODEL]
        moves()(ollama)
        session.provider.ask("POST /api/chat", {"model": MODEL, "messages": [], "stream": False})
        ollama.models[MODEL] = ours
        return RIGHT

    [(_, outcome)] = session_child.run(session, TASK, then)
    assert (outcome.state, outcome.causes) == ("invalid", (LOADED,))


def test_a_name_that_was_written_again_is_not_confirmed(session: Session, ollama: Ollama) -> None:
    """The model is the same one at the end. Nobody knows what it was in between."""

    def then() -> Outcome:
        moves(OURS, modified="2026-01-02T00:00:00Z")(ollama)
        return RIGHT

    [_, outcome] = next(session_child.run(session, TASK, then))
    assert (outcome.state, outcome.causes) == ("interrupted", (NOBODY, AGAIN))


def test_a_model_that_is_not_there_after_its_answer_is_not_confirmed(
    session: Session, ollama: Ollama
) -> None:
    ollama.meanwhile = lambda ollama: ollama._loaded.clear()
    [_, outcome] = next(session_child.run(session, TASK))
    assert (outcome.state, outcome.causes) == ("interrupted", (NOBODY, NOT_THERE))


def test_one_that_left_at_the_end_was_seen_before(session: Session, ollama: Ollama) -> None:
    """Ollama takes it from the memory after some minutes, and the judge may take longer."""

    def then() -> Outcome:
        ollama._loaded.clear()
        return RIGHT

    [(_, outcome)] = session_child.run(session, TASK, then)
    assert outcome.state == "concluded"


# ---------- what went wrong besides it ----------


@pytest.mark.parametrize(
    ("happens", "adds"),
    [(removed, ()), (silent, ()), (moves(), (NAME,))],
    ids=["removed", "silent", "moved"],
)
@pytest.mark.parametrize(
    "before",
    [
        ended("interrupted", "provider: cut"),
        ended("invalid", "relay: another request", "tree: changed"),
    ],
    ids=["interrupted", "invalid"],
)
def test_what_went_wrong_is_not_forgotten(
    session: Session, ollama: Ollama, before: Outcome, happens: Happens, adds: tuple[str, ...]
) -> None:
    """That nobody knows the model says nothing more of what has no result. That it was another
    one does, and somebody has to look at it."""

    def then() -> Outcome:
        happens(ollama)
        return before

    [_, outcome] = next(session_child.run(session, TASK, then))
    assert outcome.causes == (*before.causes, *adds)
    assert outcome.state == ("invalid" if adds else before.state)
    assert attempt_of(session).end["identity"]["state"] == ("another" if adds else "unknown")


@pytest.mark.parametrize(
    ("error", "cause"),
    [
        (ConnectionResetError(), "infrastructure: ConnectionResetError"),
        (KeyError("answer"), "evaluator: KeyError"),
    ],
    ids=["of the machine", "of the evaluator"],
)
def test_what_broke_is_confirmed_too(
    session: Session, ollama: Ollama, error: Exception, cause: str
) -> None:
    def breaks() -> Outcome:
        moves()(ollama)
        raise error

    [_, outcome] = next(session_child.run(session, TASK, breaks))
    assert (outcome.state, outcome.causes) == ("invalid", (cause, NAME))


# ---------- when Ollama ends ----------


def starts_again(session: Session, ollama: Ollama) -> None:
    """As ``Inference.ready`` does when the server is not there any more."""

    def ready() -> None:
        if ollama.says:
            ollama.says.clear()
            session.inference.starts += 1

    session.inference.ready = ready  # type: ignore[method-assign]


def test_who_ended_with_the_server_is_confirmed_by_the_next_one(
    session: Session, ollama: Ollama
) -> None:
    """A model without memory for it may take the whole of Ollama down. It has to be seen which
    one did, or it would never be known that it does not fit in this hardware."""
    starts_again(session, ollama)

    def then() -> Outcome:
        silent(ollama)
        return ended(success=False, failure=OUT_OF_MEMORY, origin="hardware")

    [(_, outcome)] = session_child.run(session, TASK, then)
    assert (outcome.state, outcome.result["failure"]) == ("concluded", OUT_OF_MEMORY)
    assert (outcome.result["identity"]["restarted"], outcome.result["ollamaStarts"]) == (True, 2)


def test_a_server_that_does_not_start_again_confirms_nothing(
    session: Session, ollama: Ollama
) -> None:
    ready = iter((None, OSError("it does not start")))

    def start() -> None:
        if error := next(ready):
            raise error

    session.inference.ready = start  # type: ignore[method-assign]

    def then() -> Outcome:
        silent(ollama)
        return RIGHT

    [_, outcome] = next(session_child.run(session, TASK, then))
    assert (outcome.state, outcome.causes) == ("interrupted", (NOBODY, SILENT))


# ---------- how it goes on ----------


def test_three_in_a_row_stop_the_evaluation(session: Session, ollama: Ollama) -> None:
    """Whatever the reason was each time. It does not go on for ever, and it goes on when somebody
    says what was corrected."""
    reasons = iter((removed, silent, says(TAGS, {}), nothing))

    def then() -> Outcome:
        next(reasons)(ollama)
        return RIGHT

    ran = session_child.run(session, TASK, then)
    for _ in range(3):
        [_, outcome] = next(ran)
        assert (outcome.state, outcome.causes[0]) == ("interrupted", NOBODY)
        ollama.says.clear()
        ollama.models[MODEL] = FakeModel(MODEL, digest=OURS)
    with pytest.raises(EvaluationError, match="3 interruptions in a row by the same cause"):
        next(ran)
    session.workplace.executions.resume("e1", "Ollama was updated")
    # The key spent its attempts, and another one has a result.
    [(_, outcome)] = session_child.run(session, CLOSED.development[1], then)
    assert outcome.state == "concluded"


def test_who_was_not_confirmed_runs_again(session: Session, ollama: Ollama) -> None:
    reasons = iter((silent, nothing))

    def then() -> Outcome:
        next(reasons)(ollama)
        return RIGHT

    states = []
    for _, outcome in session_child.run(session, TASK, then):
        ollama.says.clear()
        states.append(outcome.state)
    assert states == ["interrupted", "concluded"]


def test_the_time_of_who_was_not_confirmed_counts(
    session: Session, ollama: Ollama, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The machine worked, and the phase waits for a person before another attempt begins."""
    Clock.at = datetime(2026, 12, 25, tzinfo=UTC)
    monkeypatch.setattr(evaluation, "datetime", Clock)
    monkeypatch.setattr(phases, "HOURS", {**phases.HOURS, "F1": 1.0})
    plan = session.phases(Candidates((MODEL,), ()))

    def then() -> Outcome:
        removed(ollama)
        Clock.at += timedelta(hours=plan.limit("F1"))
        return RIGHT

    session_child.replace_trial(session, then)
    ran = plan.run("F1", session.run)
    assert next(ran)[1].causes == (NOBODY, NOT_LISTED)
    ollama.models[MODEL] = FakeModel(MODEL, digest=OURS)
    with pytest.raises(PhaseError, match="F1 took all of the time it has"):
        next(ran)
    assert len(ollama.chats()) == 1


# ---------- what is said of a model ----------


def test_the_page_does_not_say_that_a_model_failed(session: Session, ollama: Ollama) -> None:
    """One success, and two failures that nobody knows of which model they are."""
    ends = iter(((nothing, True), (removed, False), (moves(), False)))
    [known] = [session.configurations[session.configuration(MODEL)].facts]

    def then() -> Outcome:
        happens, right = next(ends)
        happens(ollama)
        return ended(**{**task(right, 60), "facts": known, "firstRequest": "same"})

    for case in CLOSED.development[:3]:
        next(session_child.run(session, case, then))
        ollama.models[MODEL] = FakeModel(MODEL, digest=OURS)
    of = (session.workplace.executions, session.facts, "e1", CLOSED, Candidates((MODEL,), ()))
    page = sections(Report(*of).page())
    [_, rate] = page["Triagem"]
    assert rate[1:5] == ["1", "1", "1", "**100%** (21% a 100%)"]
    assert "Mapa das falhas" not in page
    stopped = {(row[-3], row[-2]) for row in page["Sem resultado"][1:]}
    assert stopped == {("interrompida", f"{NOBODY}; {NOT_LISTED}"), ("inválida", NAME)}


@pytest.fixture
def record(tmp_path: Path) -> Iterator[Record]:
    record = Record(tmp_path / "eval")
    yield record
    record.place.close()


def old(record: Record, right: bool, simulated: bool = False, model: str = "s") -> None:
    """Results of when nobody wrote which model answered."""
    said = about(model)
    said["provider"] = {**said["provider"], "simulated": simulated}
    ends = {case: {**end, "identity": None} for case, end in every(right).items()}
    record.add(ends, said)


def test_an_old_result_of_a_real_model_counts_for_nothing(record: Record) -> None:
    """It may be of the model of its name. Nobody can say it, and nobody makes it up."""
    old(record, right=True)
    page = record.page()
    # It is in no table: neither the rates nor the phases, with the reference that they choose.
    assert page.keys() == {"O que foi avaliado", "Resultados que não valem", "Sem resultado"}
    [said] = page["Resultados que não valem"][0]
    assert f"ninguém confirmou qual modelo respondeu: **{len(every(True))}**" in said
    assert dict(page["O que foi avaliado"])["Execuções com resultado"] == "0"


def test_an_old_result_of_a_simulated_model_is_read_as_before(record: Record) -> None:
    old(record, right=True, simulated=True)
    page = record.page()
    assert page["Triagem"][1][1:4] == [str(len(every(True)))] * 3
    assert [row[1] for row in page["Fases"][1:3]] == ["2 de 6", "6 de 12"]
    assert "Resultados que não valem" not in page


# ---------- what stays written ----------


def test_the_record_says_what_was_seen(session: Session, ollama: Ollama) -> None:
    """Enough for somebody else to come to the same conclusion, and nothing that is private."""

    def then() -> Outcome:
        moves()(ollama)
        return RIGHT

    list(session_child.run(session, TASK, then))
    end = attempt_of(session).end
    identity = {**end["identity"]}
    [doubt] = identity.pop("doubts")
    seconds, last = identity.pop("seconds"), identity.pop("last")
    assert identity == {
        **{"expected": OURS, "loaded": OURS, "state": "another"},
        # Before the load, after it, after the answer and at the end.
        **{"looks": 4, "confirmed": 3, "restarted": False},
    }
    assert datetime.fromisoformat(doubt.pop("at")) == datetime.fromisoformat(last)
    assert doubt == {"when": "at the end", "tags": THEIRS, "ps": [OURS], "why": [NAME]}
    assert 0 <= seconds < 10
    text = json.dumps(end)
    assert not [word for word in (str(session.setting.folder), str(ollama.address)) if word in text]


def test_what_nobody_answered_is_not_made_up(session: Session, ollama: Ollama) -> None:
    def then() -> Outcome:
        silent(ollama)
        return RIGHT

    next(session_child.run(session, TASK, then))
    identity = attempt_of(session).end["identity"]
    [doubt] = identity["doubts"]
    assert (identity["state"], identity["loaded"]) == ("unknown", OURS)
    assert (doubt["tags"], doubt["ps"], doubt["why"]) == (None, None, [SILENT])


def test_what_does_not_fit_in_this_hardware_is_known(session: Session, ollama: Ollama) -> None:
    """It is said of a model as much as a rate is, so somebody saw which one it was."""

    def trial(key: Key, _: Path, seen: Any) -> Outcome:
        try:
            seen.load(session_child.WINDOW)
        except NotLoadedError as error:
            not_shown = {"shown": False}
            return by_hardware(session.workplace.executions, key, str(error), not_shown)
        raise AssertionError("it loaded")

    session._trial = lambda _: trial  # type: ignore[assignment,method-assign,return-value]
    key = Key("e1", "baseline", session.configuration(MODEL), TASK, 1)
    ollama.models[MODEL] = dataclasses.replace(ollama.models[MODEL], fits=False)
    states = [(outcome.state, outcome.causes) for _, outcome in session.run([key])]
    assert states == [("interrupted", (OUT_OF_MEMORY,)), ("concluded", ())]
    for attempt in session.workplace.executions.attempts(key):
        identity = attempt.end["identity"]
        assert (identity["state"], identity["loaded"]) == ("same", None)


@pytest.mark.parametrize("happens", [removed, moves()], ids=["unknown", "another"])
def test_what_does_not_fit_twice_has_to_be_the_same_model(
    session: Session, ollama: Ollama, happens: Happens
) -> None:
    """Once may be bad luck, and a model that nobody knows does not take the place of the first."""
    executions = session.workplace.executions

    def lost() -> Outcome:
        [key] = {key for key, _ in executions.all()}
        outcome = by_hardware(executions, key, OUT_OF_MEMORY, {}, "finished")
        if len(executions.attempts(key)) == 1:
            happens(ollama)
        return outcome

    ran = session_child.run(session, TASK, lost)
    [key, first] = next(ran)
    ollama.models[MODEL] = FakeModel(MODEL, digest=OURS)
    if first.state == "invalid":
        executions.void([key], "the name was put back")
        ran = session_child.run(session, TASK, lost)
    assert [outcome.state for _, outcome in ran] == ["interrupted", "concluded"]


def test_nothing_is_asked_of_a_model_that_changed_while_it_was_described(
    session: Session, ollama: Ollama
) -> None:
    """Its configuration would have the digest of one model and the template of another."""
    ollama.says["POST /api/show"] = lambda client: (
        moves()(ollama),
        FakeOllama.serve(ollama, client),
    )[1]
    with pytest.raises(providers.ProviderError, match="changed while it was described"):
        session.configuration(MODEL)
    assert not session.configurations


@pytest.mark.parametrize(
    ("happens", "cause"),
    [(moves(), NAME), (moves(OURS, modified="2026-01-02T00:00:00Z"), AGAIN)],
    ids=["another", "written again"],
)
def test_what_is_asked_for_a_configuration_is_answered_by_its_model(
    session: Session, ollama: Ollama, happens: Happens, cause: str
) -> None:
    """Whether it repeats itself is a fact of the model as much as its template is."""
    ollama.meanwhile = happens
    with pytest.raises(witness.NotConfirmedError, match=cause):
        session.configuration(MODEL, controlled=True)
    assert not session.configurations
