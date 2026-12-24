"""Routes of contract engine-api v1.7. Every route sits behind ``SecurityGuard``."""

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
    AgentStepRequest,
    CancelResponse,
    ChatRequest,
    CodeAnalysisRequest,
    DocumentRequest,
    EchoRequest,
    ErrorBody,
    ErrorCode,
    ErrorResponse,
    ExecutorStepRequest,
    HealthResponse,
    InferenceTestRequest,
    MemoryNotesRequest,
    ModelDeleteResponse,
    ModelDetails,
    ModelListResponse,
    ModelPullRequest,
    ModelRequest,
    PlannerStepRequest,
    RequirementsReviewRequest,
    ShutdownResponse,
    to_json,
)
from docgen_ai.operations import OperationAlreadyRunningError, OperationRegistry
from docgen_ai.pipelines import (
    chat,
    code_analysis,
    debugger,
    documenter,
    documents,
    echo,
    executor,
    inference_test,
    memory_notes,
    model_pull,
    planner,
    requirements_review,
    reviewer,
    runner,
)
from docgen_ai.providers.base import ModelNotFoundError, ModelProvider, ProviderError
from docgen_ai.providers.fake import FakeProvider
from docgen_ai.security import SecurityGuard

log = logging.getLogger(__name__)

NDJSON = "application/x-ndjson"
_GUARDED: dict[int | str, dict[str, Any]] = {
    400: {"model": ErrorResponse, "description": "Host header is not 127.0.0.1:<port>."},
    401: {"model": ErrorResponse, "description": "Missing or invalid token."},
}
_STREAM: dict[int | str, dict[str, Any]] = {
    **_GUARDED,
    200: {"content": {NDJSON: {}}, "description": "NDJSON stream of StreamEvent."},
    409: {"model": ErrorResponse},
    413: {"model": ErrorResponse},
}
_PROVIDER: dict[int | str, dict[str, Any]] = {**_GUARDED, 503: {"model": ErrorResponse}}
_MODEL: dict[int | str, dict[str, Any]] = {
    **_PROVIDER,
    404: {"model": ErrorResponse},
    413: {"model": ErrorResponse},
}


def _error(
    status: int, code: ErrorCode, message: str, operation_id: UUID | None = None
) -> JSONResponse:
    body = ErrorResponse(error=ErrorBody(code=code, message=message, operation_id=operation_id))
    return JSONResponse(status_code=status, content=body.model_dump(mode="json", exclude_none=True))


def _provider_error(error: ProviderError) -> JSONResponse:
    status = 404 if isinstance(error, ModelNotFoundError) else 503
    return _error(status, error.code, error.message)


def build_api(
    registry: OperationRegistry,
    request_shutdown: Callable[[], None],
    provider: ModelProvider | None = None,
) -> FastAPI:
    """The FastAPI application without the guard; ``create_app`` is what gets served."""
    models: ModelProvider = provider if provider is not None else FakeProvider()

    def operation(operation_id: UUID, work: runner.Work) -> StreamingResponse | JSONResponse:
        try:
            cancelled = registry.start(operation_id)
        except OperationAlreadyRunningError:
            return _error(
                409,
                ErrorCode.OPERATION_ALREADY_RUNNING,
                "an operation with this id is already running",
                operation_id,
            )

        async def lines() -> AsyncIterator[str]:
            try:
                async for event in runner.run(operation_id, cancelled, work):
                    yield to_json(event) + "\n"
            finally:
                registry.finish(operation_id)

        return StreamingResponse(lines(), media_type=NDJSON)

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

    @api.get(
        "/v1/health",
        response_model=HealthResponse,
        response_model_exclude_none=True,
        responses=_GUARDED,
    )
    async def health() -> HealthResponse:
        provider_status = await models.status()
        return HealthResponse(
            status="ok" if provider_status.status == "available" else "degraded",
            engine_version=ENGINE_VERSION,
            contract_version=CONTRACT_VERSION,
            providers={models.name: provider_status},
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
        safe_operation_id = str(operation_id).replace("\r", "").replace("\n", "")
        log.info("operation %s: cancellation requested", safe_operation_id)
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

    # ---------- models (1.2) ----------

    @api.get(
        "/v1/models",
        response_model=ModelListResponse,
        response_model_exclude_none=True,
        responses=_PROVIDER,
    )
    async def list_models() -> ModelListResponse | JSONResponse:
        try:
            return ModelListResponse(provider=models.name, models=await models.list_models())
        except ProviderError as error:
            return _provider_error(error)

    @api.post(
        "/v1/models/details",
        response_model=ModelDetails,
        response_model_exclude_none=True,
        responses=_MODEL,
    )
    async def model_details(request: ModelRequest) -> ModelDetails | JSONResponse:
        try:
            return await models.model_details(request.name)
        except ProviderError as error:
            return _provider_error(error)

    @api.post("/v1/models/delete", response_model=ModelDeleteResponse, responses=_MODEL)
    async def delete_model(request: ModelRequest) -> ModelDeleteResponse | JSONResponse:
        try:
            await models.delete_model(request.name)
        except ProviderError as error:
            return _provider_error(error)
        log.info("model deleted on request")
        return ModelDeleteResponse(name=request.name)

    @api.post(
        "/v1/models/pull", response_class=StreamingResponse, response_model=None, responses=_STREAM
    )
    async def pull_model(request: ModelPullRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: model_pull.run(request, models, emitter)
        )

    # ---------- pipelines (1.2) ----------

    @api.post(
        "/v1/pipelines/inference-test",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_inference_test(request: InferenceTestRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: inference_test.run(request, models, emitter)
        )

    @api.post(
        "/v1/pipelines/code-analysis",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_code_analysis(request: CodeAnalysisRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: code_analysis.run(request, models, emitter)
        )

    @api.post(
        "/v1/pipelines/documents",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_documents(request: DocumentRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: documents.run(request, models, emitter)
        )

    @api.post(
        "/v1/pipelines/chat",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_chat(request: ChatRequest) -> StreamingResponse | JSONResponse:
        return operation(request.operation_id, lambda emitter: chat.run(request, models, emitter))

    # ---------- requirements (1.3) ----------

    @api.post(
        "/v1/pipelines/requirements-review",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_requirements_review(
        request: RequirementsReviewRequest,
    ) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id,
            lambda emitter: requirements_review.run(request, models, emitter),
        )

    # ---------- agents (1.5 to 1.7) ----------

    @api.post(
        "/v1/agents/planner/step",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_planner_step(request: PlannerStepRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: planner.run(request, models, emitter)
        )

    @api.post(
        "/v1/agents/executor/step",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_executor_step(request: ExecutorStepRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: executor.run(request, models, emitter)
        )

    @api.post(
        "/v1/agents/reviewer/step",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_reviewer_step(request: AgentStepRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: reviewer.run(request, models, emitter)
        )

    @api.post(
        "/v1/agents/debugger/step",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_debugger_step(request: AgentStepRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: debugger.run(request, models, emitter)
        )

    @api.post(
        "/v1/agents/documenter/step",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def run_documenter_step(request: AgentStepRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: documenter.run(request, models, emitter)
        )

    @api.post(
        "/v1/agents/memory/notes",
        response_class=StreamingResponse,
        response_model=None,
        responses=_STREAM,
    )
    async def propose_memory_notes(request: MemoryNotesRequest) -> StreamingResponse | JSONResponse:
        return operation(
            request.operation_id, lambda emitter: memory_notes.run(request, models, emitter)
        )

    return api


def create_app(
    *,
    token: str,
    allowed_host: str,
    registry: OperationRegistry | None = None,
    request_shutdown: Callable[[], None] = lambda: None,
    provider: ModelProvider | None = None,
) -> ASGIApp:
    api = build_api(registry or OperationRegistry(), request_shutdown, provider)
    return SecurityGuard(api, token=token, allowed_host=allowed_host)
