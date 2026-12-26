"""What does not count for a model may still have shown it a case (plan, sections 5.3 and 6.4).

Whether a result is valid and whether a model saw something are two questions. An execution whose
model nobody confirmed answers no to the first, and that does not change the second.
"""

import dataclasses
import threading
from collections.abc import Callable, Iterator
from pathlib import Path

import pytest
import session_child
from conftest import MODEL, Run, made_again
from docgen_eval import session as sessions
from docgen_eval import witness
from docgen_eval.evaluation import CUT, Attempt, Key, Outcome, Workplace
from docgen_eval.fake_ollama import FakeModel
from docgen_eval.frozen import Frozen, close
from docgen_eval.httpd import Client
from docgen_eval.session import Session
from test_exposure import CASES, KEPT, REVIEW, SEED, STEP, a_task_and_a_step, record, source
from test_identity import OURS, RIGHT, TAGS, Happens, Ollama, moves, nothing, removed, silent


@pytest.fixture(autouse=True)
def of_the_review(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> Path:
    """The list of another draw. The steps were made again for it, so nothing else is wrong with
    that draw. The session still has the ones that it opened with."""
    monkeypatch.setattr(witness, "PAUSE", 0.0)
    file = tmp_path / "of-the-review.json"
    close(CASES, made_again(monkeypatch), REVIEW).write(file)
    return file


@pytest.fixture
def ollama() -> Iterator[Ollama]:
    with Ollama() as ollama:
        yield ollama


@pytest.fixture
def opened(folder: Path, ollama: Ollama) -> Iterator[Callable[..., Session]]:
    """A session with the fake model. If it is not simulated, it is taken for a real one."""
    those: list[Session] = []

    def opened(*, simulated: bool = False) -> Session:
        those.append(session_child.opened(folder, ollama.address, simulated=simulated))
        return those[-1]

    yield opened
    for session in those:
        session.workplace.close()


@dataclasses.dataclass
class After:
    """What anybody finds later, and what happens to whoever draws the cases again."""

    attempts: list[tuple[Key, Attempt]]
    shown: list[tuple[Key, Attempt]]
    """The ones that a list which reserves these cases would not go with."""
    results: int
    status: int
    error: str
    changed: bool


@pytest.fixture
def after(run: Run, folder: Path, frozen: Path, of_the_review: Path) -> Callable[[], After]:
    def after() -> After:
        executions, facts = record(folder)
        shown = Frozen.load(of_the_review).shown(facts.of_real_models(executions))
        before = frozen.read_bytes()
        status, _, error = run(*SEED)
        changed = frozen.read_bytes() != before
        results = len(executions.concluded())
        return After(list(executions.all()), shown, results, status, error, changed)

    return after


def refused(after: After, times: int = 1) -> bool:
    """Whether the draw was refused for what so many executions showed, with nothing written."""
    assert not [name for name in KEPT if name in after.error]
    why = f"executions with a real model: {times}" in after.error
    return after.status == 1 and why and not after.changed


# ---------- shown, and not confirmed ----------


@pytest.mark.parametrize(
    ("happens", "state"),
    [(moves(), "invalid"), (removed, "interrupted"), (silent, "interrupted")],
    ids=["another model", "removed", "silent"],
)
@a_task_and_a_step
def test_what_does_not_count_was_shown_all_the_same(
    opened: Callable[..., Session],
    ollama: Ollama,
    after: Callable[[], After],
    asked: str,
    happens: Happens,
    state: str,
) -> None:
    def then() -> Outcome:
        happens(ollama)
        return RIGHT

    session = opened()
    [key, outcome] = next(session_child.run(session, asked, then))
    assert (outcome.state, len(ollama.chats())) == (state, 1)
    session.workplace.close()

    found = after()
    assert found.results == 0
    [(known, attempt)] = found.attempts
    assert (known, attempt.state) == (key, state)
    assert attempt.exposure is not None
    assert attempt.exposure.source == source(asked).id
    assert found.shown == found.attempts
    assert refused(found)


class Silence(Ollama):
    """It stops answering which models there are the so many-th time after it had the case."""

    def __init__(self, time: int) -> None:
        super().__init__()
        self.time, self.times = time, 0
        self.reached, self.ends = threading.Event(), threading.Event()

    def serve(self, client: Client) -> None:
        if client.route == TAGS and self.chats():
            self.times += 1
            if self.times == self.time:
                self.reached.set()
                self.ends.wait(60)
        super().serve(client)


@pytest.mark.parametrize("simulated", [False, True], ids=["real", "simulated"])
@pytest.mark.parametrize("time", [1, 2], ids=["after the answer", "at the end"])
@a_task_and_a_step
def test_who_dies_while_it_confirms_leaves_what_was_shown(
    folder: Path, after: Callable[[], After], asked: str, time: int, simulated: bool
) -> None:
    """There was an answer already, and it is of nobody. The next evaluator finds the attempt."""
    with Silence(time) as ollama:
        try:
            session_child.killed(
                *(folder, asked, ollama.address, ollama.reached.is_set), simulated=simulated
            )
        finally:
            ollama.ends.set()
        assert len(ollama.chats()) == 1
    next_one = Workplace(folder)
    assert len(next_one.recovered) == 1
    next_one.close()

    found = after()
    [(_, attempt)] = found.attempts
    assert (attempt.state, attempt.causes, found.results) == ("interrupted", [CUT], 0)
    assert "identity" not in attempt.end
    assert attempt.exposure is not None
    assert attempt.exposure.source == source(asked).id
    if simulated:
        assert (found.shown, found.status) == ([], 0)
    else:
        assert found.shown == found.attempts
        assert refused(found)


# ---------- and then a result ----------


@pytest.mark.parametrize("happens", [silent, moves()], ids=["unknown", "another model"])
@a_task_and_a_step
def test_a_result_does_not_erase_what_there_was_before_it(
    opened: Callable[..., Session],
    ollama: Ollama,
    after: Callable[[], After],
    folder: Path,
    asked: str,
    happens: Happens,
) -> None:
    happen = iter((happens, nothing))

    def then() -> Outcome:
        next(happen)(ollama)
        return RIGHT

    session = opened()
    executions = session.workplace.executions
    [key, first] = next(session_child.run(session, asked, then))
    before = (folder / "executions.jsonl").read_bytes()
    ollama.says.clear()
    ollama.models[MODEL] = FakeModel(MODEL, digest=OURS)
    if first.state == "invalid":
        # Somebody saw what it was, and it does not count. What it showed is not taken back.
        executions.void([key], "the name was put back")
    [(_, second)] = session_child.run(session, asked, then)
    assert second.state == "concluded"
    session.workplace.close()
    assert (folder / "executions.jsonl").read_bytes().startswith(before)

    found = after()
    assert found.results == 1
    states = ["void" if first.state == "invalid" else "interrupted", "concluded"]
    assert [attempt.state for _, attempt in found.attempts] == states
    assert [attempt.end["identity"]["state"] for _, attempt in found.attempts] == [
        "another" if first.state == "invalid" else "unknown",
        "same",
    ]
    assert found.shown == found.attempts
    assert refused(found, times=2)


def test_the_case_that_a_step_was_taken_from_stays_known(
    opened: Callable[..., Session], ollama: Ollama, after: Callable[[], After]
) -> None:
    """The step was made again, of a case that nobody reserves, and has a result with it. What the
    model had in the first attempt was the other case."""
    session = opened()
    then = iter((removed, nothing))

    def end() -> Outcome:
        next(then)(ollama)
        return RIGHT

    next(session_child.run(session, STEP, end))
    ollama.models[MODEL] = FakeModel(MODEL, digest=OURS)
    session.steps = sessions.load_steps(CASES)
    step = session.steps[STEP]
    session.steps[STEP] = dataclasses.replace(
        step, case=next(case for name, case in CASES.items() if name not in KEPT)
    )
    [(_, outcome)] = session_child.run(session, STEP, end)
    assert outcome.state == "concluded"
    session.workplace.close()

    found = after()
    first, second = (attempt for _, attempt in found.attempts)
    assert first.exposure is not None
    assert second.exposure is not None
    assert (first.exposure.source, second.exposure.source) == (
        *(source(STEP).id, session.steps[STEP].case.id),
    )
    assert [attempt for _, attempt in found.shown] == [first]
    assert found.status == 1


# ---------- the simulated ones ----------


@pytest.mark.parametrize(
    ("happens", "state"),
    [(nothing, "concluded"), (moves(), "invalid"), (removed, "interrupted")],
    ids=["confirmed", "another model", "removed"],
)
@a_task_and_a_step
def test_what_was_simulated_stops_no_draw(
    opened: Callable[..., Session],
    ollama: Ollama,
    after: Callable[[], After],
    asked: str,
    happens: Happens,
    state: str,
) -> None:
    """It is confirmed as the others are, and nobody learns anything of a model from it."""

    def then() -> Outcome:
        happens(ollama)
        return RIGHT

    session = opened(simulated=True)
    [_, outcome] = next(session_child.run(session, asked, then))
    assert outcome.state == state
    session.workplace.close()
    found = after()
    assert (found.shown, found.status, found.results) == ([], 0, state == "concluded")
