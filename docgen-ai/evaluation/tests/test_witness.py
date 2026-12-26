"""What each time that Ollama is asked says, and what the record accepts because of it."""

import dataclasses
from collections.abc import Callable, Iterator, Mapping
from pathlib import Path
from typing import Any

import pytest
from conftest import MODEL
from docgen_eval import witness as witnesses
from docgen_eval.evaluation import (
    EvaluationError,
    Executions,
    Exposure,
    Key,
    Outcome,
    confirmed,
)
from docgen_eval.facts import Facts
from docgen_eval.journal import Journal, JournalError
from docgen_eval.provider import Provider
from docgen_eval.publishing import EXECUTIONS, FACTS, PublishingError, publish
from docgen_eval.relay import CHAT, CallRecord
from docgen_eval.witness import DOUBTS, TRIES, NotConfirmedError, Witness
from test_configurations import about, whole
from test_identity import (
    LOADED,
    NAME,
    NOBODY,
    OURS,
    PS,
    RIGHT,
    SILENT,
    TAGS,
    THEIRS,
    Ollama,
    moves,
    removed,
    says,
    silent,
)

AT = "2026-12-26T00:00:00.000+00:00"
EXPOSURE = Exposure(facts="f" * 64, simulated=False, source="one", asked="a" * 64)


@pytest.fixture
def ollama(monkeypatch: pytest.MonkeyPatch) -> Iterator[Ollama]:
    monkeypatch.setattr(witnesses, "PAUSE", 0.0)
    with Ollama() as ollama:
        yield ollama


@pytest.fixture
def witness(ollama: Ollama) -> Witness:
    return Witness(Provider(ollama.address), MODEL, OURS)


def call(ended: str = "complete") -> CallRecord:
    return CallRecord(1, CHAT, "", ended=ended)


def identity(outcome: Outcome) -> Mapping[str, Any]:
    found: Mapping[str, Any] = outcome.result["identity"]
    return found


# ---------- one look ----------


def test_who_asked_nothing_knows_nothing(witness: Witness) -> None:
    assert witness.state == "unknown"


def test_the_loaded_ones_are_asked_first(ollama: Ollama, witness: Witness) -> None:
    """A model leaves the memory by itself, and its name does not go anywhere."""
    witness.load(8192)
    ollama.asked.clear()
    witness.answered(call())
    assert ollama.asked == [PS, TAGS]


@pytest.mark.parametrize(("fails", "says_it"), [(TAGS, LOADED), (PS, NAME)])
def test_one_list_is_enough_to_say_that_it_is_another(
    ollama: Ollama, witness: Witness, fails: str, says_it: str
) -> None:
    """Even if the other one does not answer. It is not asked again: it is already known."""
    witness.load(8192)
    moves()(ollama)
    witness._provider.ask("POST /api/chat", {"model": MODEL, "messages": [], "stream": False})
    ollama.asked.clear()
    says(fails, {"error": "busy"}, 503)(ollama)
    outcome = witness.confirm(RIGHT)
    assert (outcome.state, outcome.causes) == ("invalid", (says_it,))
    assert ollama.asked == [PS, TAGS]


def test_what_fails_for_a_moment_is_asked_again(ollama: Ollama, witness: Witness) -> None:
    witness.load(8192)
    fails = iter([True] * (TRIES - 1) + [False])

    def says_it_later(client: Any) -> None:
        if next(fails):
            client.answer_json(503, {"error": "busy"})
        else:
            super(Ollama, ollama).serve(client)

    ollama.says[TAGS] = says_it_later
    outcome = witness.confirm(RIGHT)
    assert (outcome.state, identity(outcome)["doubts"]) == ("concluded", [])


def test_a_doubt_says_what_the_last_try_saw(ollama: Ollama, witness: Witness) -> None:
    """One list answered at first and then stopped, so nobody can say that it still holds."""
    witness.load(8192)
    says(PS, {"error": "busy"}, 503)(ollama)
    answers = iter([True])

    def answers_once(client: Any) -> None:
        if next(answers, False):
            super(Ollama, ollama).serve(client)
        else:
            client.answer_json(503, {"error": "busy"})

    ollama.says[TAGS] = answers_once
    [doubt] = identity(witness.confirm(RIGHT))["doubts"]
    assert (doubt["tags"], doubt["ps"]) == (None, None)


def test_what_fails_is_not_asked_for_ever(ollama: Ollama, witness: Witness) -> None:
    witness.load(8192)
    ollama.asked.clear()
    silent(ollama)
    assert witness.confirm(RIGHT).causes == (NOBODY, SILENT)
    assert ollama.asked == [PS, TAGS] * TRIES


def test_the_failure_of_the_evaluator_while_it_asks_confirms_nothing(
    ollama: Ollama, witness: Witness, monkeypatch: pytest.MonkeyPatch
) -> None:
    """In the threads of the relay nobody would see the exception."""
    witness.load(8192)

    def breaks(*_: Any) -> Any:
        raise KeyError("digest")

    with monkeypatch.context() as broken:
        broken.setattr(Provider, "named", breaks)
        with pytest.raises(KeyError):
            witness.answered(call())
    outcome = witness.confirm(RIGHT)
    assert (outcome.state, outcome.causes) == (
        "interrupted",
        (NOBODY, "provider: nobody finished asking about the model"),
    )


# ---------- all of them ----------


@pytest.mark.parametrize("end", ["error", "cut", "unreachable", "client_closed", "stopped"])
def test_nothing_depends_on_a_call_without_an_answer(
    ollama: Ollama, witness: Witness, end: str
) -> None:
    """Ollama may have ended with it. What the execution is then was already said by the call."""
    witness.load(8192)
    silent(ollama)
    witness.answered(call(end))
    ollama.says.clear()
    outcome = witness.confirm(RIGHT)
    assert outcome.state == "concluded"
    assert [doubt["when"] for doubt in identity(outcome)["doubts"]] == ["after call 1"]


def test_the_model_may_have_left_after_a_call_without_an_answer(
    ollama: Ollama, witness: Witness
) -> None:
    """Whoever reads the record finds no doubt there. Ollama may have been started again."""
    witness.load(8192)
    ollama._loaded.clear()
    witness.answered(call("cut"))
    outcome = witness.confirm(RIGHT)
    assert (outcome.state, identity(outcome)["doubts"]) == ("concluded", [])


def test_what_was_not_needed_is_no_cause(ollama: Ollama, witness: Witness) -> None:
    """The same cause three times in a row stops the evaluation, so it is only what it was."""
    witness.load(8192)
    silent(ollama)
    witness.answered(call("cut"))
    ollama.says.clear()
    removed(ollama)
    outcome = witness.confirm(RIGHT)
    assert outcome.causes == (NOBODY, "provider: the model is not in its list")
    assert len(identity(outcome)["doubts"]) == 2


def test_another_model_is_seen_even_after_a_call_without_an_answer(
    ollama: Ollama, witness: Witness
) -> None:
    witness.load(8192)
    ours = ollama.models[MODEL]
    moves()(ollama)
    witness.answered(call("cut"))
    ollama.models[MODEL] = ours
    assert witness.confirm(RIGHT).causes == (NAME,)


def test_a_result_needs_that_somebody_saw_the_model_loaded(witness: Witness) -> None:
    """The name is right, and nobody loaded anything. It is not a defect of the model."""
    outcome = witness.confirm(RIGHT)
    assert outcome.causes == (NOBODY, "provider: nobody saw which model was loaded")
    assert identity(outcome)["loaded"] is None
    assert identity(outcome)["state"] == "unknown"


def test_the_record_does_not_grow_with_the_doubts(ollama: Ollama, witness: Witness) -> None:
    witness.load(8192)
    ollama._loaded.clear()
    for _ in range(3 * DOUBTS):
        witness.answered(call())
    found = identity(witness.confirm(RIGHT))
    assert (len(found["doubts"]), found["looks"], found["confirmed"]) == (
        *(DOUBTS, 3 * DOUBTS + 3),
        3,
    )


def test_what_stays_of_a_result_without_a_model_is_what_was_asked(
    ollama: Ollama, witness: Witness
) -> None:
    """The rest of it would be read as something that a model did."""
    asked = {"product": "a", "facts": "b", "source": "c", "firstRequest": "d"}
    witness.load(8192)
    moves()(ollama)
    outcome = witness.confirm(
        Outcome("concluded", (), {**asked, "success": True, "seconds": {"total": 1}, "calls": []})
    )
    assert outcome.result.keys() == {*asked, "identity"}


@pytest.mark.parametrize("memory", ["leaves", "may have it", "has it"])
def test_what_is_there_before_the_load_says_nothing(
    ollama: Ollama, witness: Witness, memory: Any
) -> None:
    """It is of the execution before, and leaves before the model is loaded again."""
    provider = Provider(ollama.address)
    moves()(ollama)
    provider.renew(MODEL, 8192)
    moves(OURS)(ollama)
    if memory == "leaves":
        witness.expect("before the load", memory)
    else:
        with pytest.raises(NotConfirmedError, match="the one that is loaded is another one"):
            witness.expect("later", memory)


# ---------- the record ----------


def key(digest: str = OURS) -> Key:
    return Key("e1", "baseline", whole(about(MODEL, digest=digest)), "one", 1)


def says_so(**others: Any) -> dict[str, Any]:
    return {"identity": {"state": "same", "expected": OURS, "loaded": OURS, **others}}


UNCONFIRMED: dict[str, dict[str, Any]] = {
    "nothing": {},
    "unknown": says_so(state="unknown"),
    "another": says_so(state="another"),
    "what was loaded is not said": says_so(loaded=None),
    "another was loaded": says_so(loaded=THEIRS),
    "nothing of what was expected": {"identity": {"state": "same", "loaded": OURS}},
    "a text": {"identity": "same"},
    "the model of another configuration": says_so(expected=THEIRS, loaded=THEIRS),
}


@pytest.mark.parametrize("end", UNCONFIRMED.values(), ids=UNCONFIRMED)
def test_the_record_has_no_result_that_nobody_confirmed(
    tmp_path: Path, end: dict[str, Any]
) -> None:
    """Neither when it is written nor when it is read. The last one is a result of another model,
    and the name of its configuration says of which one it should be."""
    journal = Journal(tmp_path / EXECUTIONS)
    executions = Executions(journal)
    executions.begin(key(), EXPOSURE)
    before = journal.path.read_bytes()
    with pytest.raises(EvaluationError, match="nobody confirmed that it is of the model"):
        executions.end(key(), 1, "concluded", success=True, **end)
    assert journal.path.read_bytes() == before
    about_it = {"key": dataclasses.asdict(key()), "attempt": 1, "state": "concluded", "causes": []}
    journal.append({"event": "end", "at": AT, **about_it, "success": True, **end})
    before = journal.path.read_bytes()
    with pytest.raises(JournalError, match=r"line 2: .*nobody confirmed that it is of the model"):
        Executions(Journal(journal.path))
    assert journal.path.read_bytes() == before


def test_what_had_no_model_says_which_one_did_not_load(tmp_path: Path) -> None:
    executions = Executions(Journal(tmp_path / EXECUTIONS))
    executions.begin(key(), EXPOSURE)
    executions.end(key(), 1, "concluded", success=False, shown=False, **says_so(loaded=None))
    end = executions.result(key())
    assert end is not None
    assert confirmed(end)


def test_an_attempt_without_a_result_needs_no_evidence(tmp_path: Path) -> None:
    executions = Executions(Journal(tmp_path / EXECUTIONS))
    executions.begin(key(), EXPOSURE)
    executions.end(key(), 1, "interrupted", ["provider: cut"])
    assert [attempt.state for attempt in executions.attempts(key())] == ["interrupted"]


def test_a_person_does_not_change_which_model_it_was(tmp_path: Path) -> None:
    executions = Executions(Journal(tmp_path / EXECUTIONS))
    executions.begin(key(), EXPOSURE)
    judged = {"judgement": {"case": "a" * 64, "right": True}}
    executions.end(key(), 1, "concluded", success=True, **judged, **says_so())
    again = {"judgement": {"case": "b" * 64, "right": False}, **says_so(loaded=THEIRS)}
    with pytest.raises(EvaluationError, match="showed something else"):
        executions.judge(key(), 1, "the check was wrong", **again)


@pytest.mark.parametrize(
    ("end", "counts"),
    [
        (says_so(), True),
        (says_so(state="unknown"), False),
        ({}, False),
    ],
    ids=["confirmed", "unknown", "nothing"],
)
def test_the_first_loss_of_memory_counts_if_it_was_of_this_model(
    tmp_path: Path, end: dict[str, Any], counts: bool
) -> None:
    executions = Executions(Journal(tmp_path / EXECUTIONS))
    executions.begin(key(), EXPOSURE)
    executions.end(key(), 1, "interrupted", ["hardware: out of memory"], **end)
    assert executions.interrupted_by(key(), "hardware: out of memory") is counts


# ---------- what is published ----------


@pytest.fixture
def old_record(tmp_path: Path) -> Callable[[bool], Path]:
    """The folder of an evaluator that did not say which model answered."""

    def write(simulated: bool) -> Path:
        folder = tmp_path / "eval"
        folder.mkdir()
        known = about(MODEL)
        known["provider"] = {**known["provider"], "simulated": simulated}
        facts = Facts(Journal(folder / FACTS)).add(known)
        executions = Executions(Journal(folder / EXECUTIONS))
        executions.end(key(), executions.begin(key()), "concluded", success=True, facts=facts)
        return folder

    return write


def test_only_the_results_of_a_known_model_are_published(
    old_record: Callable[[bool], Path], tmp_path: Path
) -> None:
    folder, results = old_record(False), tmp_path / "results"
    with pytest.raises(PublishingError, match="nobody confirmed which model gave 1 of the results"):
        publish(folder, results)
    assert not results.exists()


def test_what_was_simulated_is_published_as_before(
    old_record: Callable[[bool], Path], tmp_path: Path
) -> None:
    folder, results = old_record(True), tmp_path / "results"
    publish(folder, results)
    assert (results / EXECUTIONS).read_bytes() == (folder / EXECUTIONS).read_bytes()
