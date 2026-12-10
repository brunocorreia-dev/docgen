"""Pydantic models of contract engine-api v1 (contracts/engine-api/v1/openapi.yaml).

The contract is hand-written and is the source of truth (D-06); these models follow it and the
contract tests check them against its examples and schemas.
"""

from enum import StrEnum
from typing import Annotated, Any, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field


class _Model(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True)


ContractVersion = Annotated[str, Field(pattern=r"^[0-9]+\.[0-9]+$")]


class ErrorCode(StrEnum):
    UNAUTHORIZED = "UNAUTHORIZED"
    INVALID_HOST = "INVALID_HOST"
    VALIDATION_ERROR = "VALIDATION_ERROR"
    CONTRACT_MISMATCH = "CONTRACT_MISMATCH"
    OPERATION_NOT_FOUND = "OPERATION_NOT_FOUND"
    OPERATION_ALREADY_RUNNING = "OPERATION_ALREADY_RUNNING"
    PROVIDER_UNAVAILABLE = "PROVIDER_UNAVAILABLE"
    MODEL_NOT_FOUND = "MODEL_NOT_FOUND"
    OUTPUT_INVALID = "OUTPUT_INVALID"
    CANCELLED = "CANCELLED"
    TIMEOUT = "TIMEOUT"
    INTERNAL_ERROR = "INTERNAL_ERROR"


# ---------- Handshake (stdin/stdout) ----------


class HandshakeInput(_Model):
    token: Annotated[str, Field(pattern=r"^[0-9a-f]{64}$")]


class HandshakeReady(_Model):
    event: Literal["ready"] = "ready"
    port: Annotated[int, Field(ge=1, le=65535)]
    engine_version: Annotated[str, Field(min_length=1)]
    contract_version: ContractVersion


class HandshakeFailed(_Model):
    event: Literal["failed"] = "failed"
    code: ErrorCode
    message: str


# ---------- Lifecycle ----------


class ProviderStatus(_Model):
    status: Literal["available", "unavailable"]
    version: str | None = None
    detail: str | None = None


class HealthResponse(_Model):
    status: Literal["ok", "degraded"]
    engine_version: str
    contract_version: ContractVersion
    providers: dict[str, ProviderStatus]


class ShutdownResponse(_Model):
    status: Literal["shutting_down"] = "shutting_down"


class CancelResponse(_Model):
    operation_id: UUID
    status: Literal["cancelling"] = "cancelling"


# ---------- Errors ----------


class ErrorBody(_Model):
    code: ErrorCode
    message: str
    operation_id: UUID | None = None


class ErrorResponse(_Model):
    error: ErrorBody


# ---------- Pipelines ----------


class EchoRequest(_Model):
    operation_id: UUID
    text: Annotated[str, Field(min_length=1, max_length=10000)]
    delay_ms: Annotated[int, Field(ge=0, le=1000)] = 0


class EchoResult(_Model):
    text: str


# ---------- Streaming events (NDJSON) ----------


class Provenance(_Model):
    provider: str
    model: str
    parameters: dict[str, Any] | None = None
    prompt_version: str
    result_schema_version: str


class _Event(_Model):
    operation_id: UUID
    seq: Annotated[int, Field(ge=0)]


class ProgressEvent(_Event):
    type: Literal["progress"] = "progress"
    stage: str
    percent: Annotated[float, Field(ge=0, le=100)] | None = None


class TokenEvent(_Event):
    type: Literal["token"] = "token"
    text: str


class ResultEvent(_Event):
    type: Literal["result"] = "result"
    payload: dict[str, Any]
    provenance: Provenance


class ErrorEvent(_Event):
    type: Literal["error"] = "error"
    error: ErrorBody


StreamEvent = Annotated[
    ProgressEvent | TokenEvent | ResultEvent | ErrorEvent, Field(discriminator="type")
]


def to_json(model: BaseModel) -> str:
    """Wire form: optional fields that are not set are left out, as in the contract examples."""
    return model.model_dump_json(exclude_none=True)
