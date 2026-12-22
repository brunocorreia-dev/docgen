"""Every example of contracts/engine-api/v1 is valid for the engine's models and the contract."""

import json
from typing import Any

import pytest
import yaml
from jsonschema import Draft202012Validator
from pydantic import BaseModel, TypeAdapter, ValidationError
from referencing import Registry, Resource
from referencing.jsonschema import DRAFT202012

from docgen_ai import CONTRACT_VERSION, contract
from tests.conftest import CONTRACT_DIR, EXAMPLES

JSON_EXAMPLES: dict[str, type[BaseModel]] = {
    "cancel-response.json": contract.CancelResponse,
    "chat-request.json": contract.ChatRequest,
    "code-analysis-request.json": contract.CodeAnalysisRequest,
    "document-request.json": contract.DocumentRequest,
    "requirements-review-request.json": contract.RequirementsReviewRequest,
    "planner-step-request.json": contract.PlannerStepRequest,
    "executor-step-request.json": contract.ExecutorStepRequest,
    "reviewer-step-request.json": contract.AgentStepRequest,
    "debugger-step-request.json": contract.AgentStepRequest,
    "documenter-step-request.json": contract.AgentStepRequest,
    "memory-notes-request.json": contract.MemoryNotesRequest,
    "echo-request.json": contract.EchoRequest,
    "error-operation-already-running.json": contract.ErrorResponse,
    "error-operation-not-found.json": contract.ErrorResponse,
    "error-provider-unavailable.json": contract.ErrorResponse,
    "error-unauthorized.json": contract.ErrorResponse,
    "error-validation.json": contract.ErrorResponse,
    "handshake-failed.json": contract.HandshakeFailed,
    "handshake-input.json": contract.HandshakeInput,
    "handshake-input-ollama.json": contract.HandshakeInput,
    "handshake-ready.json": contract.HandshakeReady,
    "health-response.json": contract.HealthResponse,
    "inference-test-request.json": contract.InferenceTestRequest,
    "model-delete-response.json": contract.ModelDeleteResponse,
    "model-details.json": contract.ModelDetails,
    "model-list-response.json": contract.ModelListResponse,
    "model-pull-request.json": contract.ModelPullRequest,
    "model-request.json": contract.ModelRequest,
    "shutdown-response.json": contract.ShutdownResponse,
}
STREAM_EXAMPLES = [
    "stream-events.ndjson",
    "stream-events-cancelled.ndjson",
    "stream-events-echo.ndjson",
    "stream-events-pull.ndjson",
    "stream-events-inference-test.ndjson",
    "stream-events-code-analysis.ndjson",
    "stream-events-document.ndjson",
    "stream-events-chat.ndjson",
    "stream-events-requirements-review.ndjson",
    "stream-events-planner-tools.ndjson",
    "stream-events-planner-plan.ndjson",
    "stream-events-executor-changes.ndjson",
    "stream-events-reviewer-review.ndjson",
    "stream-events-debugger-diagnosis.ndjson",
    "stream-events-documenter-changes.ndjson",
    "stream-events-memory-notes.ndjson",
]
# Result payload schema of each pipeline stream example.
RESULT_PAYLOADS: dict[str, type[BaseModel]] = {
    "stream-events-echo.ndjson": contract.EchoResult,
    "stream-events-pull.ndjson": contract.ModelPullResult,
    "stream-events-inference-test.ndjson": contract.InferenceTestResult,
    "stream-events-code-analysis.ndjson": contract.CodeAnalysisResult,
    "stream-events-document.ndjson": contract.DocumentResult,
    "stream-events-chat.ndjson": contract.ChatResult,
    "stream-events-requirements-review.ndjson": contract.RequirementsReviewResult,
    "stream-events-planner-tools.ndjson": contract.PlannerStepResult,
    "stream-events-planner-plan.ndjson": contract.PlannerStepResult,
    "stream-events-executor-changes.ndjson": contract.ExecutorStepResult,
    "stream-events-reviewer-review.ndjson": contract.ReviewerStepResult,
    "stream-events-debugger-diagnosis.ndjson": contract.DebuggerStepResult,
    "stream-events-documenter-changes.ndjson": contract.DocumenterStepResult,
    "stream-events-memory-notes.ndjson": contract.MemoryNotesResult,
}
EVENTS: TypeAdapter[Any] = TypeAdapter(contract.StreamEvent)


def spec() -> dict[str, Any]:
    loaded: dict[str, Any] = yaml.safe_load(
        (CONTRACT_DIR / "openapi.yaml").read_text(encoding="utf-8")
    )
    return loaded


def schema_validator(name: str) -> Draft202012Validator:
    resource = Resource.from_contents(spec(), default_specification=DRAFT202012)
    registry: Registry[Any] = Registry().with_resource("urn:contract", resource)
    return Draft202012Validator(
        {"$ref": f"urn:contract#/components/schemas/{name}"},
        registry=registry,
        format_checker=Draft202012Validator.FORMAT_CHECKER,
    )


def wire(model: BaseModel) -> Any:
    return json.loads(contract.to_json(model))


def test_every_example_is_covered() -> None:
    assert {p.name for p in EXAMPLES.iterdir()} == set(JSON_EXAMPLES) | set(STREAM_EXAMPLES)


@pytest.mark.parametrize(("name", "model"), sorted(JSON_EXAMPLES.items()))
def test_json_example_round_trips_through_the_model(name: str, model: type[BaseModel]) -> None:
    original = json.loads((EXAMPLES / name).read_text(encoding="utf-8"))

    parsed = model.model_validate(original)

    assert parsed.model_dump(mode="json", exclude_unset=True) == original
    schema_validator(model.__name__).validate(wire(parsed))


@pytest.mark.parametrize("name", STREAM_EXAMPLES)
def test_stream_example_round_trips_and_ends_once(name: str) -> None:
    lines = [line for line in (EXAMPLES / name).read_text(encoding="utf-8").splitlines() if line]
    events = [EVENTS.validate_json(line) for line in lines]

    assert [wire(event) for event in events] == [json.loads(line) for line in lines]
    assert [event.seq for event in events] == list(range(len(events)))
    endings = [event for event in events if event.type in {"result", "error"}]
    assert endings == [events[-1]]
    validator = schema_validator("StreamEvent")
    for event in events:
        validator.validate(wire(event))


@pytest.mark.parametrize(("name", "model"), sorted(RESULT_PAYLOADS.items()))
def test_result_payload_matches_its_schema(name: str, model: type[BaseModel]) -> None:
    last = (EXAMPLES / name).read_text(encoding="utf-8").splitlines()[-1]
    payload = json.loads(last)["payload"]

    parsed = model.model_validate(payload)

    assert parsed.model_dump(mode="json", exclude_unset=True) == payload
    schema_validator(model.__name__).validate(payload)


@pytest.mark.parametrize(
    ("schema", "invalid"),
    [
        ("HandshakeInput", {"token": "a" * 64, "ollama_url": "http://192.168.0.10:11434"}),
        ("HandshakeInput", {"token": "a" * 64, "ollama_url": "https://127.0.0.1:11434"}),
        ("HandshakeInput", {"token": "a" * 64, "ollama_url": "http://127.0.0.1.evil.com"}),
        ("ModelRequest", {"name": "../etc/passwd"}),
        ("ModelRequest", {"name": ""}),
        (
            "ChatRequest",
            {"operation_id": "0b7e2a52-6c1d-4f7e-9a3b-2d5c8e1f4a60", "model": "m", "messages": []},
        ),
        (
            "InferenceTestRequest",
            {
                "operation_id": "0b7e2a52-6c1d-4f7e-9a3b-2d5c8e1f4a60",
                "model": "m",
                "parameters": {"temperature": 3},
            },
        ),
        (
            "CodeAnalysisRequest",
            {
                "operation_id": "0b7e2a52-6c1d-4f7e-9a3b-2d5c8e1f4a60",
                "model": "m",
                "project_name": "p",
                "context": {"files": []},
                "context_window": 100,
            },
        ),
        ("PlannerStepResult", {}),
        ("PlannerStepResult", {"tool_calls": []}),
        ("PlannerStepResult", {"tool_calls": [{"tool": "read_file"}] * 4}),
        ("PlannerStepResult", {"tool_calls": [{"tool": "../sh"}]}),
        (
            "PlannerStepResult",
            {
                "tool_calls": [{"tool": "read_file", "argument": "a"}],
                "plan": {
                    "summary": "s",
                    "steps": [{"title": "t", "description": "d"}],
                    "acceptance_criteria": ["c"],
                },
            },
        ),
    ],
)
def test_model_and_contract_reject_the_same_invalid_input(
    schema: str, invalid: dict[str, Any]
) -> None:
    assert not schema_validator(schema).is_valid(invalid)
    with pytest.raises(ValidationError):
        getattr(contract, schema).model_validate(invalid)


@pytest.mark.parametrize(
    "invalid",
    [
        {"operation_id": "not-a-uuid", "text": "a"},
        {"operation_id": "0b7e2a52-6c1d-4f7e-9a3b-2d5c8e1f4a60", "text": ""},
        {"operation_id": "0b7e2a52-6c1d-4f7e-9a3b-2d5c8e1f4a60", "text": "a", "delay_ms": 1001},
        {"operation_id": "0b7e2a52-6c1d-4f7e-9a3b-2d5c8e1f4a60", "text": "a", "extra": 1},
    ],
)
def test_model_and_contract_reject_the_same_invalid_echo_request(invalid: dict[str, Any]) -> None:
    assert not schema_validator("EchoRequest").is_valid(invalid)
    with pytest.raises(ValidationError):
        contract.EchoRequest.model_validate(invalid)


def test_error_codes_match_the_contract() -> None:
    assert {code.value for code in contract.ErrorCode} == set(
        spec()["components"]["schemas"]["ErrorCode"]["enum"]
    )


def test_contract_version_matches_the_engine() -> None:
    assert spec()["info"]["version"] == CONTRACT_VERSION
    assert CONTRACT_DIR.name == "v" + CONTRACT_VERSION.split(".")[0]
