"""Runs one operation and turns it into the NDJSON events of the contract.

A pipeline is a coroutine that receives an ``Emitter`` for its progress and token events and
returns its validated payload with the provenance. The runner:

- numbers the events (``seq`` from 0, one per event);
- sends a ``progress`` event with stage ``waiting_for_model`` whenever nothing happened for
  ``heartbeat_seconds`` (the Java side times out a silent stream);
- cancels the pipeline task when the operation is cancelled, which closes the request to the
  provider, and ends the stream with ``CANCELLED``;
- turns provider failures, invalid model output and unexpected errors into one ``error`` event.

A stream always ends with exactly one ``result`` or ``error`` event.
"""

import asyncio
import contextlib
import logging
from collections.abc import AsyncIterator, Callable, Coroutine
from dataclasses import dataclass
from typing import Any
from uuid import UUID

from pydantic import BaseModel

from docgen_ai.contract import (
    ErrorBody,
    ErrorCode,
    ErrorEvent,
    ProgressEvent,
    Provenance,
    ResultEvent,
    TokenEvent,
)
from docgen_ai.providers.base import ProviderError

log = logging.getLogger(__name__)

HEARTBEAT_SECONDS = 10.0
HEARTBEAT_STAGE = "waiting_for_model"

type Event = ProgressEvent | TokenEvent | ResultEvent | ErrorEvent


class OutputInvalidError(Exception):
    """The model's answer did not pass validation, even after the allowed retries."""


class InputTooLargeError(Exception):
    """The request is valid but cannot fit the model's context window; the message says why."""


@dataclass(frozen=True)
class _Progress:
    stage: str
    percent: float | None


@dataclass(frozen=True)
class _Token:
    text: str


class Emitter:
    """Where a pipeline reports progress and streamed text; the runner numbers and sends them."""

    def __init__(self) -> None:
        self._queue: asyncio.Queue[_Progress | _Token] = asyncio.Queue()

    def progress(self, stage: str, percent: float | None = None) -> None:
        if percent is not None:
            percent = min(max(percent, 0.0), 100.0)
        self._queue.put_nowait(_Progress(stage, percent))

    def token(self, text: str) -> None:
        if text:
            self._queue.put_nowait(_Token(text))


type Work = Callable[[Emitter], Coroutine[Any, Any, tuple[BaseModel, Provenance]]]


class _Sequence:
    def __init__(self, operation_id: UUID) -> None:
        self.operation_id = operation_id
        self._next = 0

    def take(self) -> dict[str, Any]:
        seq = self._next
        self._next += 1
        return {"operation_id": self.operation_id, "seq": seq}

    def event(self, item: _Progress | _Token) -> Event:
        if isinstance(item, _Token):
            return TokenEvent(**self.take(), text=item.text)
        return ProgressEvent(**self.take(), stage=item.stage, percent=item.percent)

    def error(self, code: ErrorCode, message: str) -> ErrorEvent:
        return ErrorEvent(
            **self.take(),
            error=ErrorBody(code=code, message=message, operation_id=self.operation_id),
        )


async def run(
    operation_id: UUID,
    cancelled: asyncio.Event,
    work: Work,
    heartbeat_seconds: float = HEARTBEAT_SECONDS,
) -> AsyncIterator[Event]:
    emitter = Emitter()
    sequence = _Sequence(operation_id)
    task: asyncio.Task[tuple[BaseModel, Provenance]] = asyncio.create_task(work(emitter))
    cancel_wait = asyncio.create_task(cancelled.wait())
    queue = emitter._queue
    try:
        while True:
            getter = asyncio.create_task(queue.get())
            done, _ = await asyncio.wait(
                {getter, task, cancel_wait},
                timeout=heartbeat_seconds,
                return_when=asyncio.FIRST_COMPLETED,
            )
            if getter in done:
                yield sequence.event(getter.result())
                continue
            getter.cancel()
            with contextlib.suppress(asyncio.CancelledError):
                await getter
            if cancel_wait in done and not task.done():
                task.cancel()
                with contextlib.suppress(BaseException):
                    await task
                yield sequence.error(ErrorCode.CANCELLED, "operation cancelled by request")
                return
            if task in done:
                while not queue.empty():
                    yield sequence.event(queue.get_nowait())
                yield _ending(sequence, task)
                return
            yield sequence.event(_Progress(HEARTBEAT_STAGE, None))
    finally:
        # Also reached when the client goes away and the stream is closed mid-way.
        for pending in (task, cancel_wait):
            if not pending.done():
                pending.cancel()
                with contextlib.suppress(BaseException):
                    await pending


def _ending(sequence: _Sequence, task: "asyncio.Task[tuple[BaseModel, Provenance]]") -> Event:
    try:
        payload, provenance = task.result()
    except asyncio.CancelledError:
        return sequence.error(ErrorCode.CANCELLED, "operation cancelled")
    except ProviderError as error:
        return sequence.error(error.code, error.message)
    except OutputInvalidError as error:
        return sequence.error(ErrorCode.OUTPUT_INVALID, str(error))
    except InputTooLargeError as error:
        return sequence.error(ErrorCode.VALIDATION_ERROR, str(error))
    except Exception as error:
        log.error("pipeline failed: %s", type(error).__name__, exc_info=error)
        return sequence.error(ErrorCode.INTERNAL_ERROR, "internal error")
    return ResultEvent(
        **sequence.take(),
        payload=payload.model_dump(mode="json", exclude_none=True),
        provenance=provenance,
    )
