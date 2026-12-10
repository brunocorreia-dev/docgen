import json
import uuid

from fastapi.testclient import TestClient

from docgen_ai import CONTRACT_VERSION, ENGINE_VERSION
from docgen_ai.operations import OperationRegistry


def events(text: str) -> list[dict[str, object]]:
    return [json.loads(line) for line in text.splitlines() if line]


def test_health_reports_degraded_without_providers(client: TestClient) -> None:
    response = client.get("/v1/health")

    assert response.status_code == 200
    assert response.json() == {
        "status": "degraded",
        "engine_version": ENGINE_VERSION,
        "contract_version": CONTRACT_VERSION,
        "providers": {},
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
    client: TestClient, registry: OperationRegistry
) -> None:
    running = uuid.uuid4()
    cancelled = registry.start(running)

    response = client.post(f"/v1/operations/{running}/cancel")

    assert response.status_code == 202
    assert response.json() == {"operation_id": str(running), "status": "cancelling"}
    assert cancelled.is_set()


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


def test_cancel_with_a_non_uuid_id_is_a_validation_error(client: TestClient) -> None:
    response = client.post("/v1/operations/not-a-uuid/cancel")

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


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
