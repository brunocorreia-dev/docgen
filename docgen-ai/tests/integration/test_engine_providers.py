"""The real engine process with its model providers (Phase 05)."""

import secrets
import socket
import uuid
from collections.abc import Iterator

import pytest

from tests.integration.engine_process import Engine


def closed_loopback_port() -> int:
    """A loopback port nobody listens on, to stand for an Ollama that is not running."""
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
        probe.bind(("127.0.0.1", 0))
        port: int = probe.getsockname()[1]
    return port


@pytest.fixture
def without_ollama() -> Iterator[Engine]:
    engine = Engine()
    try:
        ready = engine.handshake(
            secrets.token_hex(32), ollama_url=f"http://127.0.0.1:{closed_loopback_port()}"
        )
        assert ready["event"] == "ready"
        yield engine
    finally:
        engine.stop()


@pytest.fixture
def with_fake() -> Iterator[Engine]:
    engine = Engine("--fake-provider")
    try:
        assert engine.handshake(secrets.token_hex(32))["event"] == "ready"
        yield engine
    finally:
        engine.stop()


def test_without_ollama_the_engine_runs_degraded(without_ollama: Engine) -> None:
    status, _, health = without_ollama.request("GET", "/v1/health")

    assert status == 200
    assert health["status"] == "degraded"
    assert health["providers"]["ollama"]["status"] == "unavailable"

    status, _, body = without_ollama.request("GET", "/v1/models")
    assert status == 503
    assert body["error"]["code"] == "PROVIDER_UNAVAILABLE"


def test_without_ollama_a_pipeline_ends_with_provider_unavailable(without_ollama: Engine) -> None:
    body = {
        "operation_id": str(uuid.uuid4()),
        "model": "llama3.2:1b",
        "messages": [{"role": "user", "content": "hi"}],
    }
    with without_ollama.stream("/v1/pipelines/chat", body) as events:
        received = list(events)

    assert received[-1]["type"] == "error"
    assert received[-1]["error"]["code"] == "PROVIDER_UNAVAILABLE"


def test_a_non_loopback_ollama_address_fails_the_handshake() -> None:
    engine = Engine()
    try:
        failed = engine.handshake(secrets.token_hex(32), ollama_url="http://192.0.2.10:11434")
        assert failed["event"] == "failed"
        assert failed["code"] == "VALIDATION_ERROR"
        assert engine.wait() != 0
    finally:
        engine.stop()


def test_the_fake_provider_drives_a_whole_chat(with_fake: Engine) -> None:
    body = {
        "operation_id": str(uuid.uuid4()),
        "model": "fake-model",
        "messages": [{"role": "user", "content": "How is it built?"}],
        "context": {"files": [{"path": "pom.xml", "content": "<project/>"}]},
    }
    with with_fake.stream("/v1/pipelines/chat", body) as events:
        received = list(events)

    result = received[-1]
    assert result["type"] == "result"
    assert result["payload"]["message"]["content"] == "Fake reply to: How is it built?"
    assert result["payload"]["context_files"] == ["pom.xml"]
    assert result["provenance"]["provider"] == "fake"
    assert b"fake model provider" in with_fake.output()
