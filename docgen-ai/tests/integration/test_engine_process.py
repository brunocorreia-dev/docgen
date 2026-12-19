"""The real engine process: handshake, loopback, authentication, streaming and shutdown."""

import http.client
import json
import os
import secrets
import signal
import socket
import time
import uuid
from collections.abc import Iterator

import pytest

from docgen_ai import CONTRACT_VERSION
from tests.integration.engine_process import Engine


@pytest.fixture
def engine() -> Iterator[Engine]:
    started = Engine()
    try:
        yield started
    finally:
        started.stop()


@pytest.fixture
def ready(engine: Engine) -> Engine:
    handshake = engine.handshake(secrets.token_hex(32))
    assert handshake["event"] == "ready"
    return engine


def test_handshake_is_the_first_stdout_line_and_health_answers(engine: Engine) -> None:
    started = time.monotonic()
    handshake = engine.handshake(secrets.token_hex(32))
    elapsed = time.monotonic() - started

    assert handshake["event"] == "ready"
    assert handshake["contract_version"] == CONTRACT_VERSION
    assert 1 <= handshake["port"] <= 65535
    status, _, body = engine.request("GET", "/v1/health")
    assert status == 200
    assert body["contract_version"] == CONTRACT_VERSION
    print(f"engine ready in {elapsed:.2f} s")


def test_requests_without_the_token_are_refused(ready: Engine) -> None:
    status, headers, body = ready.request("GET", "/v1/health", headers={"Authorization": ""})

    assert status == 401
    assert headers.get("www-authenticate") == "Bearer"
    assert body["error"]["code"] == "UNAUTHORIZED"


def test_requests_with_another_host_are_refused(ready: Engine) -> None:
    connection = http.client.HTTPConnection("127.0.0.1", ready.port, timeout=10)
    try:
        connection.putrequest("GET", "/v1/health", skip_host=True)
        connection.putheader("Host", f"localhost:{ready.port}")
        connection.putheader("Authorization", f"Bearer {ready.token}")
        connection.endheaders()
        response = connection.getresponse()
        body = json.loads(response.read())
    finally:
        connection.close()

    assert response.status == 400
    assert body["error"]["code"] == "INVALID_HOST"


def test_only_the_loopback_interface_accepts_connections(ready: Engine) -> None:
    addresses = {
        info[4][0]
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET)
        if not str(info[4][0]).startswith("127.")
    }
    if not addresses:
        pytest.skip("this machine has no non-loopback IPv4 address to try")
    for address in addresses:
        with pytest.raises((ConnectionRefusedError, TimeoutError)):
            socket.create_connection((address, ready.port), timeout=2).close()


def test_echo_streams_and_can_be_cancelled(ready: Engine) -> None:
    operation = str(uuid.uuid4())
    text = "one two three four five six"

    with ready.stream(
        "/v1/pipelines/echo", {"operation_id": operation, "text": text, "delay_ms": 300}
    ) as events:
        received = [next(events), next(events)]
        status, _, body = ready.request("POST", f"/v1/operations/{operation}/cancel")
        received += list(events)

    assert status == 202
    assert body == {"operation_id": operation, "status": "cancelling"}
    assert [event["type"] for event in received[:2]] == ["progress", "token"]
    assert received[-1]["type"] == "error"
    assert received[-1]["error"]["code"] == "CANCELLED"
    assert [event["seq"] for event in received] == list(range(len(received)))
    status, _, _ = ready.request("POST", f"/v1/operations/{operation}/cancel")
    assert status == 404


def test_echo_completes_with_the_whole_text(ready: Engine) -> None:
    with ready.stream(
        "/v1/pipelines/echo", {"operation_id": str(uuid.uuid4()), "text": "hello engine"}
    ) as events:
        received = list(events)

    assert received[-1]["type"] == "result"
    assert received[-1]["payload"] == {"text": "hello engine"}


def test_the_shutdown_route_stops_the_process(ready: Engine) -> None:
    status, _, body = ready.request("POST", "/v1/shutdown")

    assert status == 202
    assert body == {"status": "shutting_down"}
    assert ready.wait() == 0


def test_closing_stdin_stops_the_process(ready: Engine) -> None:
    """What happens when the Java process dies: its end of the stdin pipe closes."""
    ready.close_stdin()

    assert ready.wait() == 0


@pytest.mark.skipif(os.name == "nt", reason="POSIX signal; Windows sends CTRL_C_EVENT")
def test_a_terminal_interrupt_neither_stops_the_engine_nor_its_stream(ready: Engine) -> None:
    """Ctrl+C in a terminal reaches the whole process group, the engine included.

    The Java process owns the decision to cancel: it cancels the operation and then closes
    stdin. Were the engine to die on SIGINT, the operation would end as a broken stream instead
    of a recorded cancellation.
    """
    with ready.stream(
        "/v1/pipelines/echo",
        {"operation_id": str(uuid.uuid4()), "text": "one two three four", "delay_ms": 200},
    ) as events:
        received = [next(events), next(events)]
        ready.process.send_signal(signal.SIGINT)
        received += list(events)

    assert received[-1]["type"] == "result"
    assert received[-1]["payload"] == {"text": "one two three four"}
    status, _, _ = ready.request("GET", "/v1/health")
    assert status == 200
    ready.close_stdin()
    assert ready.wait() == 0


def test_an_invalid_handshake_is_reported_and_the_process_exits(engine: Engine) -> None:
    engine.send_stdin(b'{"token": "not-a-valid-token"}\n')

    failed = engine.first_line()

    assert failed["event"] == "failed"
    assert failed["code"] == "VALIDATION_ERROR"
    assert engine.wait() == 2


def test_the_token_never_appears_in_the_output(ready: Engine) -> None:
    ready.request("GET", "/v1/health")
    ready.request("GET", "/v1/health", headers={"Authorization": "Bearer " + "0" * 64})
    ready.request("POST", "/v1/shutdown")
    ready.wait()

    output = ready.output()
    assert output
    assert ready.token.encode() not in output
