import uuid

import pytest

from docgen_ai.operations import OperationAlreadyRunningError, OperationRegistry


def test_a_running_id_cannot_start_twice() -> None:
    registry = OperationRegistry()
    operation = uuid.uuid4()
    registry.start(operation)

    with pytest.raises(OperationAlreadyRunningError):
        registry.start(operation)


def test_finish_is_idempotent_and_frees_the_id() -> None:
    registry = OperationRegistry()
    operation = uuid.uuid4()
    registry.start(operation)

    registry.finish(operation)
    registry.finish(operation)

    assert not registry.is_running(operation)
    assert not registry.cancel(operation)
    registry.start(operation)


def test_cancel_all_signals_every_operation() -> None:
    registry = OperationRegistry()
    events = [registry.start(uuid.uuid4()) for _ in range(3)]

    registry.cancel_all()

    assert all(event.is_set() for event in events)
