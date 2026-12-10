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
    "echo-request.json": contract.EchoRequest,
    "error-operation-already-running.json": contract.ErrorResponse,
    "error-operation-not-found.json": contract.ErrorResponse,
    "error-unauthorized.json": contract.ErrorResponse,
    "error-validation.json": contract.ErrorResponse,
    "handshake-failed.json": contract.HandshakeFailed,
    "handshake-input.json": contract.HandshakeInput,
    "handshake-ready.json": contract.HandshakeReady,
    "health-response.json": contract.HealthResponse,
    "shutdown-response.json": contract.ShutdownResponse,
}
STREAM_EXAMPLES = [
    "stream-events.ndjson",
    "stream-events-cancelled.ndjson",
    "stream-events-echo.ndjson",
]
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
