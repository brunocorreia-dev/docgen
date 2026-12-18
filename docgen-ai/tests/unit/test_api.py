import json
import logging
import uuid

import pytest
from fastapi.testclient import TestClient

from docgen_ai import CONTRACT_VERSION, ENGINE_VERSION
from docgen_ai.api import build_api, create_app
from docgen_ai.operations import OperationRegistry
from docgen_ai.providers.fake import FakeProvider


def events(text: str) -> list[dict[str, object]]:
    return [json.loads(line) for line in text.splitlines() if line]


def test_health_is_ok_when_the_provider_is_available(client: TestClient) -> None:
    response = client.get("/v1/health")

    assert response.status_code == 200
    assert response.json() == {
        "status": "ok",
        "engine_version": ENGINE_VERSION,
        "contract_version": CONTRACT_VERSION,
        "providers": {"fake": {"status": "available", "version": "fake"}},
    }


def test_health_is_degraded_when_the_provider_is_unavailable(
    client: TestClient, provider: FakeProvider
) -> None:
    provider.available = False

    body = client.get("/v1/health").json()

    assert body["status"] == "degraded"
    assert body["providers"] == {
        "fake": {"status": "unavailable", "detail": "fake provider switched off"}
    }


def test_shutdown_cancels_operations_and_requests_the_stop(
    client: TestClient, registry: OperationRegistry, shutdown_requests: list[bool]
) -> None:
    running = uuid.uuid4()
    cancelled = registry.start(running)

    response = client.post("/v1/shutdown")

    assert response.status_code == 202
    assert response.json() == {"status": "shutting_down"}
    assert shutdown_requests == [True]
    assert cancelled.is_set()


def test_cancel_signals_a_running_operation(
    client: TestClient, registry: OperationRegistry, caplog: pytest.LogCaptureFixture
) -> None:
    running = uuid.uuid4()
    cancelled = registry.start(running)

    with caplog.at_level(logging.INFO, logger="docgen_ai.api"):
        response = client.post(f"/v1/operations/{running}/cancel")

    assert response.status_code == 202
    assert response.json() == {"operation_id": str(running), "status": "cancelling"}
    assert cancelled.is_set()
    assert caplog.messages == [f"operation {running}: cancellation requested"]


def test_cancel_of_an_unknown_operation_is_not_found(client: TestClient) -> None:
    unknown = uuid.uuid4()

    response = client.post(f"/v1/operations/{unknown}/cancel")

    assert response.status_code == 404
    assert response.json() == {
        "error": {
            "code": "OPERATION_NOT_FOUND",
            "message": "no running operation with this id",
            "operation_id": str(unknown),
        }
    }


def test_cancel_with_a_non_uuid_id_is_a_validation_error(
    client: TestClient, caplog: pytest.LogCaptureFixture
) -> None:
    with caplog.at_level(logging.INFO, logger="docgen_ai.api"):
        response = client.post("/v1/operations/not-a-uuid%0D%0Aforged-entry/cancel")

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"
    assert caplog.messages == []


def test_echo_streams_the_text_back(client: TestClient, registry: OperationRegistry) -> None:
    operation = uuid.uuid4()

    response = client.post(
        "/v1/pipelines/echo", json={"operation_id": str(operation), "text": "hello  engine\n"}
    )

    assert response.status_code == 200
    assert response.headers["content-type"] == "application/x-ndjson"
    stream = events(response.text)
    assert [event["seq"] for event in stream] == list(range(len(stream)))
    assert {event["operation_id"] for event in stream} == {str(operation)}
    assert stream[0]["type"] == "progress"
    assert "".join(str(event["text"]) for event in stream if event["type"] == "token") == (
        "hello  engine\n"
    )
    assert stream[-1]["type"] == "result"
    assert stream[-1]["payload"] == {"text": "hello  engine\n"}
    assert not registry.is_running(operation)


def test_echo_with_a_running_id_is_a_conflict(
    client: TestClient, registry: OperationRegistry
) -> None:
    running = uuid.uuid4()
    registry.start(running)

    response = client.post("/v1/pipelines/echo", json={"operation_id": str(running), "text": "a"})

    assert response.status_code == 409
    assert response.json()["error"] == {
        "code": "OPERATION_ALREADY_RUNNING",
        "message": "an operation with this id is already running",
        "operation_id": str(running),
    }


def test_an_invalid_request_does_not_echo_its_input(client: TestClient) -> None:
    secret_like = "sk-" + "a" * 40

    response = client.post(
        "/v1/pipelines/echo",
        json={"operation_id": str(uuid.uuid4()), "text": "a", "unexpected": secret_like},
    )

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"
    assert secret_like not in response.text


def test_malformed_json_is_a_validation_error(client: TestClient) -> None:
    response = client.post(
        "/v1/pipelines/echo", content=b"{not json", headers={"Content-Type": "application/json"}
    )

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_unknown_routes_answer_with_the_error_model(client: TestClient) -> None:
    response = client.get("/v1/unknown")

    assert response.status_code == 404
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_telemetry_is_off_even_when_the_environment_asks_for_export(
    monkeypatch: pytest.MonkeyPatch, token: str, registry: OperationRegistry
) -> None:
    # With auto-configuration on, FastAPI would try to set up OTLP export at startup; without
    # the SDK installed it fails instead. Either way the engine must ignore these variables.
    monkeypatch.setenv("FASTAPI_OTEL_AUTO_CONFIGURE", "true")
    monkeypatch.setenv("OTEL_EXPORTER_OTLP_ENDPOINT", "http://collector.invalid:4318")

    api = build_api(registry, lambda: None)
    app = create_app(token=token, allowed_host="testserver", registry=registry)
    with TestClient(app) as client:
        response = client.get("/v1/health", headers={"Authorization": f"Bearer {token}"})

    assert response.status_code == 200
    assert not any(
        api._telemetry[key]  # type: ignore[literal-required]
        for key in ("auto_configure", "tracing", "metrics", "logs", "operation_spans")
    )
