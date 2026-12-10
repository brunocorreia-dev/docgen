"""Routes of contract engine-api v1.1. Every route sits behind ``SecurityGuard``."""

import logging
from collections.abc import AsyncIterator, Callable
from typing import Any
from uuid import UUID

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse, StreamingResponse
from starlette.exceptions import HTTPException
from starlette.types import ASGIApp

from docgen_ai import CONTRACT_VERSION, ENGINE_VERSION
from docgen_ai.contract import (
    CancelResponse,
    EchoRequest,
    ErrorBody,
    ErrorCode,
    ErrorResponse,
    HealthResponse,
    ShutdownResponse,
    to_json,
)
from docgen_ai.operations import OperationAlreadyRunningError, OperationRegistry
from docgen_ai.pipelines import echo
from docgen_ai.security import SecurityGuard

log = logging.getLogger(__name__)

NDJSON = "application/x-ndjson"
_GUARDED: dict[int | str, dict[str, Any]] = {
    400: {"model": ErrorResponse, "description": "Host header is not 127.0.0.1:<port>."},
    401: {"model": ErrorResponse, "description": "Missing or invalid token."},
}


def _error(
    status: int, code: ErrorCode, message: str, operation_id: UUID | None = None
) -> JSONResponse:
    body = ErrorResponse(error=ErrorBody(code=code, message=message, operation_id=operation_id))
    return JSONResponse(status_code=status, content=body.model_dump(mode="json", exclude_none=True))


def build_api(registry: OperationRegistry, request_shutdown: Callable[[], None]) -> FastAPI:
    """The FastAPI application without the guard; ``create_app`` is what gets served."""
    api = FastAPI(
        title="DocGen Engine API",
        version=CONTRACT_VERSION,
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
        # FastAPI's built-in OpenTelemetry would export to an OTLP endpoint taken from OTEL_*
        # variables when FASTAPI_OTEL_AUTO_CONFIGURE=true and the SDK is installed. The engine
        # sends nothing off the machine (local-first), so it is switched off here instead of
        # relying on the SDK being absent.
        telemetry={
            "auto_configure": False,
            "tracing": False,
            "metrics": False,
            "logs": False,
            "operation_spans": False,
        },
    )

    @api.exception_handler(RequestValidationError)
    async def invalid_request(_: Request, exc: RequestValidationError) -> JSONResponse:
        # Field location and message only: the rejected input itself is never echoed back.
        details = "; ".join(
            f"{'.'.join(str(part) for part in error['loc'][1:]) or 'body'}: {error['msg']}"
            for error in exc.errors()
        )
        return _error(422, ErrorCode.VALIDATION_ERROR, details[:500])

    @api.exception_handler(HTTPException)
    async def http_error(_: Request, exc: HTTPException) -> JSONResponse:
        return _error(exc.status_code, ErrorCode.VALIDATION_ERROR, str(exc.detail))

    @api.exception_handler(Exception)
    async def unexpected(_: Request, exc: Exception) -> JSONResponse:
        log.error("unexpected error: %s", type(exc).__name__, exc_info=exc)
        return _error(500, ErrorCode.INTERNAL_ERROR, "internal error")

    @api.get("/v1/health", response_model=HealthResponse, responses=_GUARDED)
    async def health() -> HealthResponse:
        # No model provider exists before Phase 05, so the engine reports itself as degraded.
        return HealthResponse(
            status="degraded",
            engine_version=ENGINE_VERSION,
            contract_version=CONTRACT_VERSION,
            providers={},
        )

    @api.post("/v1/shutdown", status_code=202, response_model=ShutdownResponse, responses=_GUARDED)
    async def shutdown() -> ShutdownResponse:
        log.info("shutdown requested")
        registry.cancel_all()
        request_shutdown()
        return ShutdownResponse()

    @api.post(
        "/v1/operations/{operation_id}/cancel",
        status_code=202,
        response_model=CancelResponse,
        responses={**_GUARDED, 404: {"model": ErrorResponse}},
    )
    async def cancel(operation_id: UUID) -> CancelResponse | JSONResponse:
        if not registry.cancel(operation_id):
            return _error(
                404,
                ErrorCode.OPERATION_NOT_FOUND,
                "no running operation with this id",
                operation_id,
            )
        log.info("operation %s: cancellation requested", operation_id)
        return CancelResponse(operation_id=operation_id)

    @api.post(
        "/v1/pipelines/echo",
        response_class=StreamingResponse,
        response_model=None,
        responses={
            **_GUARDED,
            200: {"content": {NDJSON: {}}, "description": "NDJSON stream of StreamEvent."},
            409: {"model": ErrorResponse},
            413: {"model": ErrorResponse},
        },
    )
    async def run_echo(request: EchoRequest) -> StreamingResponse | JSONResponse:
        try:
            cancelled = registry.start(request.operation_id)
        except OperationAlreadyRunningError:
            return _error(
                409,
                ErrorCode.OPERATION_ALREADY_RUNNING,
                "an operation with this id is already running",
                request.operation_id,
            )

        async def lines() -> AsyncIterator[str]:
            try:
                async for event in echo.run(request, cancelled):
                    yield to_json(event) + "\n"
            finally:
                registry.finish(request.operation_id)

        return StreamingResponse(lines(), media_type=NDJSON)

    return api


def create_app(
    *,
    token: str,
    allowed_host: str,
    registry: OperationRegistry | None = None,
    request_shutdown: Callable[[], None] = lambda: None,
) -> ASGIApp:
    api = build_api(registry or OperationRegistry(), request_shutdown)
    return SecurityGuard(api, token=token, allowed_host=allowed_host)
