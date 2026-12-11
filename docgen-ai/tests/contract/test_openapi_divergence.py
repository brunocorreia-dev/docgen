"""The routes and models of the engine match the hand-written contract (D-06)."""

from typing import Any, Literal, get_args, get_origin

import pytest
import yaml
from pydantic import BaseModel

from docgen_ai import contract
from docgen_ai.api import build_api
from docgen_ai.operations import OperationRegistry
from tests.conftest import CONTRACT_DIR

METHODS = {"get", "post", "put", "patch", "delete"}


def contract_spec() -> dict[str, Any]:
    spec: dict[str, Any] = yaml.safe_load(
        (CONTRACT_DIR / "openapi.yaml").read_text(encoding="utf-8")
    )
    return spec


def operations(spec: dict[str, Any]) -> dict[tuple[str, str], set[str]]:
    return {
        (path, method): set(operation["responses"])
        for path, item in spec["paths"].items()
        for method, operation in item.items()
        if method in METHODS
    }


def test_routes_and_status_codes_match_the_contract() -> None:
    generated = build_api(OperationRegistry(), lambda: None).openapi()

    assert operations(generated) == operations(contract_spec())


def constants(model: type[BaseModel]) -> set[str]:
    """Fields typed as a single literal with a default, such as ``event: Literal["ready"]``."""
    return {
        name
        for name, field in model.model_fields.items()
        if get_origin(field.annotation) is Literal and len(get_args(field.annotation)) == 1
    }


@pytest.mark.parametrize(
    "model",
    [
        contract.HandshakeInput,
        contract.HandshakeReady,
        contract.HandshakeFailed,
        contract.HealthResponse,
        contract.ProviderStatus,
        contract.ShutdownResponse,
        contract.CancelResponse,
        contract.ErrorBody,
        contract.ErrorResponse,
        contract.EchoRequest,
        contract.EchoResult,
        contract.Provenance,
        contract.ModelInfo,
        contract.ModelListResponse,
        contract.ModelRequest,
        contract.ModelDetails,
        contract.ModelDeleteResponse,
        contract.ModelPullRequest,
        contract.ModelPullResult,
        contract.InferenceParameters,
        contract.InferenceTestRequest,
        contract.InferenceMetrics,
        contract.InferenceTestResult,
        contract.ContextFile,
        contract.ContextPackage,
        contract.LanguageStat,
        contract.Dependency,
        contract.ManifestFacts,
        contract.Technology,
        contract.ProjectFacts,
        contract.AnalysisComponent,
        contract.AnalysisNarrative,
        contract.CodeAnalysisRequest,
        contract.CodeAnalysisResult,
        contract.DocumentRequest,
        contract.DocumentResult,
        contract.ChatMessage,
        contract.ChatRequest,
        contract.ChatResult,
    ],
)
def test_model_fields_match_the_contract_schema(model: type[BaseModel]) -> None:
    expected = contract_spec()["components"]["schemas"][model.__name__]
    generated = model.model_json_schema()

    assert set(generated.get("properties", {})) == set(expected.get("properties", {}))
    # A constant has a default in Pydantic, so it is optional there but always present on the wire.
    assert set(generated.get("required", [])) | constants(model) == set(
        expected.get("required", [])
    )
    assert generated.get("additionalProperties") is False
    assert expected.get("additionalProperties") is False
