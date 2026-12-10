"""Operations running in this engine process, keyed by the id the Java application created.

Only the Java application persists operations; this registry lives in memory and exists so that a
running operation can be cancelled and a duplicate id refused.
"""

import asyncio
from uuid import UUID


class OperationAlreadyRunningError(Exception):
    def __init__(self, operation_id: UUID) -> None:
        super().__init__(f"operation {operation_id} is already running")
        self.operation_id = operation_id


class OperationRegistry:
    def __init__(self) -> None:
        self._running: dict[UUID, asyncio.Event] = {}

    def start(self, operation_id: UUID) -> asyncio.Event:
        """Registers a running operation; the returned event is set when it must stop."""
        if operation_id in self._running:
            raise OperationAlreadyRunningError(operation_id)
        cancelled = asyncio.Event()
        self._running[operation_id] = cancelled
        return cancelled

    def finish(self, operation_id: UUID) -> None:
        """Idempotent: a stream that ended and its cleanup may both call it."""
        self._running.pop(operation_id, None)

    def cancel(self, operation_id: UUID) -> bool:
        cancelled = self._running.get(operation_id)
        if cancelled is None:
            return False
        cancelled.set()
        return True

    def cancel_all(self) -> None:
        for cancelled in self._running.values():
            cancelled.set()

    def is_running(self, operation_id: UUID) -> bool:
        return operation_id in self._running
