"""Diagnostic pipeline of contract 1.1: streams the input text back through the fake provider."""

import asyncio
from collections.abc import AsyncIterator

from docgen_ai.contract import (
    EchoRequest,
    EchoResult,
    ErrorBody,
    ErrorCode,
    ErrorEvent,
    ProgressEvent,
    Provenance,
    ResultEvent,
    TokenEvent,
)
from docgen_ai.providers import fake

PROVENANCE = Provenance(
    provider=fake.NAME, model="echo", prompt_version="echo-v1", result_schema_version="1"
)

type EchoEvent = ProgressEvent | TokenEvent | ResultEvent | ErrorEvent


async def run(request: EchoRequest, cancelled: asyncio.Event) -> AsyncIterator[EchoEvent]:
    """Events of one echo operation; the last one is always a ``result`` or an ``error``."""
    operation_id = request.operation_id
    seq = 0
    yield ProgressEvent(operation_id=operation_id, seq=seq, stage="echoing")
    parts: list[str] = []
    async for token in fake.stream(request.text, request.delay_ms, cancelled):
        seq += 1
        parts.append(token)
        yield TokenEvent(operation_id=operation_id, seq=seq, text=token)
    seq += 1
    if cancelled.is_set():
        yield ErrorEvent(
            operation_id=operation_id,
            seq=seq,
            error=ErrorBody(
                code=ErrorCode.CANCELLED,
                message="operation cancelled by request",
                operation_id=operation_id,
            ),
        )
        return
    yield ResultEvent(
        operation_id=operation_id,
        seq=seq,
        payload=EchoResult(text="".join(parts)).model_dump(),
        provenance=PROVENANCE,
    )
