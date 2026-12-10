import asyncio
import uuid

import pytest

from docgen_ai.contract import EchoRequest, ErrorCode
from docgen_ai.pipelines import echo
from docgen_ai.providers import fake


@pytest.mark.parametrize("text", ["hello engine", "  leading", "a\n\nb  ", "x", " "])
def test_tokens_join_back_into_the_text(text: str) -> None:
    assert "".join(fake.split_tokens(text)) == text


def test_cancelling_stops_the_stream_with_a_cancelled_error() -> None:
    async def scenario() -> list[str]:
        cancelled = asyncio.Event()
        request = EchoRequest(operation_id=uuid.uuid4(), text="one two three four", delay_ms=50)
        types: list[str] = []
        async for event in echo.run(request, cancelled):
            types.append(event.type)
            if event.type == "token":
                cancelled.set()
            if event.type == "error":
                assert event.error.code == ErrorCode.CANCELLED
                assert event.error.operation_id == request.operation_id
        return types

    assert asyncio.run(scenario()) == ["progress", "token", "error"]


def test_cancelling_interrupts_the_delay() -> None:
    async def scenario() -> float:
        cancelled = asyncio.Event()
        request = EchoRequest(operation_id=uuid.uuid4(), text="a b", delay_ms=1000)
        loop = asyncio.get_running_loop()
        loop.call_later(0.05, cancelled.set)
        started = loop.time()
        async for _ in echo.run(request, cancelled):
            pass
        return loop.time() - started

    assert asyncio.run(scenario()) < 0.5
