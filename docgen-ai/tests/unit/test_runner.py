"""The operation runner: numbering, heartbeats, cancellation and error mapping."""

import asyncio
import uuid

import pytest
from pydantic import BaseModel

from docgen_ai.contract import EchoResult, ErrorEvent, Provenance, ResultEvent
from docgen_ai.pipelines import runner
from docgen_ai.providers.base import ModelNotFoundError

pytestmark = pytest.mark.anyio

PROVENANCE = Provenance(provider="fake", model="m", prompt_version="p", result_schema_version="1")


async def collect(work: runner.Work, cancel_after: float | None = None, heartbeat: float = 10):
    cancelled = asyncio.Event()
    if cancel_after is not None:
        asyncio.get_running_loop().call_later(cancel_after, cancelled.set)
    return [event async for event in runner.run(uuid.uuid4(), cancelled, work, heartbeat)]


async def test_events_are_numbered_and_end_with_the_result() -> None:
    async def work(emitter: runner.Emitter) -> tuple[BaseModel, Provenance]:
        emitter.progress("one", 150)
        emitter.token("a")
        emitter.token("")
        return EchoResult(text="a"), PROVENANCE

    events = await collect(work)

    assert [e.seq for e in events] == [0, 1, 2]
    assert [e.type for e in events] == ["progress", "token", "result"]
    assert events[0].percent == 100
    assert isinstance(events[-1], ResultEvent)
    assert events[-1].payload == {"text": "a"}


async def test_silence_produces_heartbeats() -> None:
    async def work(emitter: runner.Emitter) -> tuple[BaseModel, Provenance]:
        await asyncio.sleep(0.35)
        return EchoResult(text="done"), PROVENANCE

    events = await collect(work, heartbeat=0.1)

    stages = [getattr(e, "stage", None) for e in events[:-1]]
    assert len(stages) >= 2
    assert set(stages) == {"waiting_for_model"}
    assert events[-1].type == "result"


async def test_cancellation_stops_the_work_and_ends_with_cancelled() -> None:
    stopped = asyncio.Event()

    async def work(emitter: runner.Emitter) -> tuple[BaseModel, Provenance]:
        try:
            await asyncio.sleep(30)
        finally:
            stopped.set()
        return EchoResult(text="never"), PROVENANCE

    events = await collect(work, cancel_after=0.05)

    assert isinstance(events[-1], ErrorEvent)
    assert events[-1].error.code == "CANCELLED"
    assert stopped.is_set()


@pytest.mark.parametrize(
    ("raised", "code", "message"),
    [
        (ModelNotFoundError("model 'x' not found"), "MODEL_NOT_FOUND", "model 'x' not found"),
        (runner.OutputInvalidError("bad output"), "OUTPUT_INVALID", "bad output"),
        (RuntimeError("secret /home/user/path"), "INTERNAL_ERROR", "internal error"),
    ],
)
async def test_failures_become_one_error_event(raised: Exception, code: str, message: str) -> None:
    async def work(emitter: runner.Emitter) -> tuple[BaseModel, Provenance]:
        emitter.progress("started")
        raise raised

    events = await collect(work)

    assert [e.type for e in events] == ["progress", "error"]
    assert (events[-1].error.code, events[-1].error.message) == (code, message)


async def test_closing_the_stream_early_cancels_the_work() -> None:
    stopped = asyncio.Event()

    async def work(emitter: runner.Emitter) -> tuple[BaseModel, Provenance]:
        emitter.progress("started")
        try:
            await asyncio.sleep(30)
        finally:
            stopped.set()
        return EchoResult(text="never"), PROVENANCE

    stream = runner.run(uuid.uuid4(), asyncio.Event(), work)
    first = await anext(stream)
    await stream.aclose()

    assert first.type == "progress"
    assert stopped.is_set()
