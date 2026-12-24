"""Pydantic models of contract engine-api v1 (contracts/engine-api/v1/openapi.yaml).

The contract is hand-written and is the source of truth (D-06); these models follow it and the
contract tests check them against its examples and schemas.
"""

from enum import StrEnum
from typing import Annotated, Any, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, model_validator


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


DEFAULT_OLLAMA_URL = "http://127.0.0.1:11434"
# Loopback only (D-23): the engine never talks to a model server on another machine.
LOOPBACK_URL_PATTERN = r"^http://(127\.0\.0\.1|localhost|\[::1\])(:[0-9]{1,5})?/?$"


class HandshakeInput(_Model):
    token: Annotated[str, Field(pattern=r"^[0-9a-f]{64}$")]
    ollama_url: Annotated[str, Field(max_length=100, pattern=LOOPBACK_URL_PATTERN)] = (
        DEFAULT_OLLAMA_URL
    )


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


# ---------- Models (1.2) ----------

ModelName = Annotated[str, Field(pattern=r"^[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}$")]


class ModelInfo(_Model):
    name: ModelName
    size_bytes: Annotated[int, Field(ge=0)]
    modified_at: str | None = None
    digest: str | None = None
    family: str | None = None
    parameter_size: str | None = None
    quantization: str | None = None


class ModelListResponse(_Model):
    provider: str
    models: list[ModelInfo]


class ModelRequest(_Model):
    name: ModelName


class ModelDetails(_Model):
    name: ModelName
    family: str | None = None
    parameter_size: str | None = None
    quantization: str | None = None
    context_length: Annotated[int, Field(ge=1)] | None = None
    capabilities: list[str] | None = None
    license_excerpt: Annotated[str, Field(max_length=2000)] | None = None


class ModelDeleteResponse(_Model):
    name: ModelName
    status: Literal["deleted"] = "deleted"


class ModelPullRequest(_Model):
    operation_id: UUID
    name: ModelName


class ModelPullResult(_Model):
    name: ModelName
    status: Literal["success"] = "success"


# ---------- Inference (1.2) ----------


class InferenceParameters(_Model):
    temperature: Annotated[float, Field(ge=0, le=2)] | None = None
    num_ctx: Annotated[int, Field(ge=512, le=1048576)] | None = None
    seed: int | None = None


class InferenceTestRequest(_Model):
    operation_id: UUID
    model: ModelName
    prompt: Annotated[str, Field(min_length=1, max_length=2000)] | None = None
    parameters: InferenceParameters | None = None


class InferenceMetrics(_Model):
    total_duration_ms: Annotated[float, Field(ge=0)]
    load_duration_ms: Annotated[float, Field(ge=0)] | None = None
    prompt_tokens: Annotated[int, Field(ge=0)] | None = None
    completion_tokens: Annotated[int, Field(ge=0)] | None = None
    tokens_per_second: Annotated[float, Field(ge=0)] | None = None


class InferenceTestResult(_Model):
    text: str
    metrics: InferenceMetrics


# ---------- Project context (1.2) ----------


class ContextFile(_Model):
    path: Annotated[str, Field(min_length=1, max_length=1024)]
    content: str
    redactions: Annotated[int, Field(ge=0)] = 0


class ContextPackage(_Model):
    files: Annotated[list[ContextFile], Field(max_length=5000)]


ContextWindow = Annotated[int, Field(ge=1024, le=1048576)]
DEFAULT_CONTEXT_WINDOW = 8192


# ---------- Code analysis (1.2) ----------


class LanguageStat(_Model):
    name: str
    files: Annotated[int, Field(ge=0)]
    lines: Annotated[int, Field(ge=0)]


class Dependency(_Model):
    name: str
    version: str | None = None
    scope: str | None = None


class ManifestFacts(_Model):
    path: str
    ecosystem: Literal["maven", "npm", "python"]
    name: str | None = None
    version: str | None = None
    dependencies: list[Dependency]
    error: str | None = None


class Technology(_Model):
    name: str
    evidence: Annotated[list[str], Field(min_length=1)]


class ProjectFacts(_Model):
    languages: list[LanguageStat]
    manifests: list[ManifestFacts]
    technologies: list[Technology]


class AnalysisComponent(_Model):
    name: Annotated[str, Field(min_length=1, max_length=200)]
    description: Annotated[str, Field(min_length=1, max_length=2000)]
    paths: Annotated[list[str], Field(max_length=50)] | None = None


class AnalysisNarrative(_Model):
    summary: Annotated[str, Field(min_length=1, max_length=4000)]
    architecture: Annotated[str, Field(min_length=1, max_length=8000)]
    components: Annotated[list[AnalysisComponent], Field(max_length=50)]
    observations: Annotated[list[Annotated[str, Field(max_length=2000)]], Field(max_length=50)]


class CodeAnalysisRequest(_Model):
    operation_id: UUID
    model: ModelName
    project_name: Annotated[str, Field(min_length=1, max_length=100)]
    context: ContextPackage
    context_window: ContextWindow = DEFAULT_CONTEXT_WINDOW
    parameters: InferenceParameters | None = None


class CodeAnalysisResult(_Model):
    facts: ProjectFacts
    narrative: AnalysisNarrative
    analyzed_files: list[str]
    chunks: Annotated[int, Field(ge=1)]


# ---------- Documents (1.2) ----------

DocumentKind = Literal["readme", "architecture"]


class DocumentRequest(_Model):
    operation_id: UUID
    model: ModelName
    kind: DocumentKind
    project_name: Annotated[str, Field(min_length=1, max_length=100)]
    context: ContextPackage
    context_window: ContextWindow = DEFAULT_CONTEXT_WINDOW
    parameters: InferenceParameters | None = None


class DocumentResult(_Model):
    kind: DocumentKind
    title: str
    markdown: str
    context_files: list[str]


# ---------- Chat (1.2) ----------


class ChatMessage(_Model):
    role: Literal["user", "assistant"]
    content: Annotated[str, Field(min_length=1, max_length=100000)]


class ChatRequest(_Model):
    operation_id: UUID
    model: ModelName
    messages: Annotated[list[ChatMessage], Field(min_length=1, max_length=200)]
    context: ContextPackage | None = None
    context_window: ContextWindow = DEFAULT_CONTEXT_WINDOW
    parameters: InferenceParameters | None = None

    @model_validator(mode="after")
    def _ends_with_user(self) -> "ChatRequest":
        if self.messages[-1].role != "user":
            raise ValueError("the last message must come from the user")
        return self


class ChatResult(_Model):
    message: ChatMessage
    context_files: list[str]


# ---------- Requirements review (1.3) ----------

RequirementCode = Annotated[str, Field(pattern=r"^REQ-[0-9]{3,5}$")]
RequirementCategory = Literal["functional", "non_functional", "constraint", "business_rule"]
RequirementPriority = Literal["must", "should", "could", "wont"]


class RequirementItem(_Model):
    code: RequirementCode
    title: Annotated[str, Field(min_length=1, max_length=200)]
    description: Annotated[str, Field(max_length=5000)] = ""
    category: RequirementCategory
    priority: RequirementPriority
    status: Literal["draft", "approved"]


class RequirementsReviewRequest(_Model):
    operation_id: UUID
    model: ModelName
    project_name: Annotated[str, Field(min_length=1, max_length=100)]
    requirements: Annotated[list[RequirementItem], Field(min_length=1, max_length=500)]
    context_window: ContextWindow = DEFAULT_CONTEXT_WINDOW
    parameters: InferenceParameters | None = None


class SuggestedRequirement(_Model):
    title: Annotated[str, Field(min_length=1, max_length=200)]
    description: Annotated[str, Field(max_length=5000)] = ""
    category: RequirementCategory
    priority: RequirementPriority


class ReviewFinding(_Model):
    kind: Literal["inconsistency", "gap", "ambiguity", "duplicate"]
    requirements: Annotated[list[RequirementCode], Field(max_length=20)] = []
    description: Annotated[str, Field(min_length=1, max_length=2000)]
    suggested_requirement: SuggestedRequirement | None = None


class RequirementsReviewResult(_Model):
    summary: Annotated[str, Field(min_length=1, max_length=4000)]
    findings: Annotated[list[ReviewFinding], Field(max_length=50)]


# ---------- Agents (1.5 to 1.7) ----------


MAX_TOOL_CALLS = 3
ToolName = Annotated[str, Field(pattern=r"^[a-z][a-z_]{0,39}$")]


class AgentTool(_Model):
    name: ToolName
    description: Annotated[str, Field(min_length=1, max_length=500)]


class AgentContextItem(_Model):
    kind: Literal["project", "snippet", "note", "plan", "tool_result", "notice", "change", "check"]
    title: Annotated[str, Field(min_length=1, max_length=400)]
    content: Annotated[str, Field(max_length=200_000)]


class PlannerStepRequest(_Model):
    operation_id: UUID
    model: ModelName
    project_name: Annotated[str, Field(min_length=1, max_length=100)]
    request: Annotated[str, Field(min_length=1, max_length=8000)]
    feedback: Annotated[str, Field(min_length=1, max_length=4000)] | None = None
    tools: Annotated[list[AgentTool], Field(max_length=20)] = []
    context: Annotated[list[AgentContextItem], Field(max_length=200)] = []
    steps_left: Annotated[int, Field(ge=1, le=50)]
    context_window: ContextWindow = DEFAULT_CONTEXT_WINDOW
    parameters: InferenceParameters | None = None


class ToolCall(_Model):
    tool: ToolName
    argument: Annotated[str, Field(max_length=1000)] = ""


class ProposedStep(_Model):
    title: Annotated[str, Field(min_length=1, max_length=200)]
    description: Annotated[str, Field(min_length=1, max_length=4000)]
    files: Annotated[
        list[Annotated[str, Field(min_length=1, max_length=400)]], Field(max_length=100)
    ] = []


ShortText = Annotated[str, Field(min_length=1, max_length=4000)]


class ProposedPlan(_Model):
    summary: ShortText
    steps: Annotated[list[ProposedStep], Field(min_length=1, max_length=50)]
    risks: Annotated[list[ShortText], Field(max_length=50)] = []
    acceptance_criteria: Annotated[list[ShortText], Field(min_length=1, max_length=50)]


class PlannerStepResult(_Model):
    """One step of the planner: tools to run before the next step, or the plan. Never both."""

    tool_calls: Annotated[list[ToolCall], Field(max_length=MAX_TOOL_CALLS)] = []
    plan: ProposedPlan | None = None

    @model_validator(mode="after")
    def _one_outcome(self) -> "PlannerStepResult":
        if bool(self.tool_calls) == (self.plan is not None):
            raise ValueError("answer with tool_calls or with a plan, exactly one of them")
        return self


class ExecutorStepRequest(_Model):
    operation_id: UUID
    model: ModelName
    project_name: Annotated[str, Field(min_length=1, max_length=100)]
    request: Annotated[str, Field(min_length=1, max_length=8000)]
    step: ProposedStep
    step_number: Annotated[int, Field(ge=1, le=1000)]
    total_steps: Annotated[int, Field(ge=1, le=1000)]
    feedback: Annotated[str, Field(min_length=1, max_length=4000)] | None = None
    tools: Annotated[list[AgentTool], Field(max_length=20)] = []
    context: Annotated[list[AgentContextItem], Field(max_length=200)] = []
    steps_left: Annotated[int, Field(ge=1, le=50)]
    context_window: ContextWindow = DEFAULT_CONTEXT_WINDOW
    parameters: InferenceParameters | None = None


class TextEdit(_Model):
    find: Annotated[str, Field(min_length=1, max_length=50_000)]
    replace: Annotated[str, Field(max_length=100_000)]


class FileChange(_Model):
    """One file of a change set. Only what its action uses may be set."""

    action: Literal["create", "modify", "delete"]
    path: Annotated[str, Field(min_length=1, max_length=400)]
    content: Annotated[str, Field(max_length=200_000)] | None = None
    edits: Annotated[list[TextEdit], Field(max_length=50)] = []

    @model_validator(mode="after")
    def _fields_of_the_action(self) -> "FileChange":
        if (self.action == "create") != (self.content is not None):
            raise ValueError("content goes with create, and only with it")
        if (self.action == "modify") != bool(self.edits):
            raise ValueError("edits go with modify, and only with it")
        return self


class ProposedChangeSet(_Model):
    """The changes of one step of the plan. No change is an answer too: the summary says why."""

    summary: ShortText
    changes: Annotated[list[FileChange], Field(max_length=50)] = []


class ExecutorStepResult(_Model):
    """One step of the executor: tools to run before the next step, or the changes. Never both."""

    tool_calls: Annotated[list[ToolCall], Field(max_length=MAX_TOOL_CALLS)] = []
    change_set: ProposedChangeSet | None = None

    @model_validator(mode="after")
    def _one_outcome(self) -> "ExecutorStepResult":
        if bool(self.tool_calls) == (self.change_set is not None):
            raise ValueError("answer with tool_calls or with a change_set, exactly one of them")
        return self


class AgentStepRequest(_Model):
    """What a step of the reviewer, the debugger or the documenter is given."""

    operation_id: UUID
    model: ModelName
    project_name: Annotated[str, Field(min_length=1, max_length=100)]
    request: Annotated[str, Field(min_length=1, max_length=8000)]
    feedback: Annotated[str, Field(min_length=1, max_length=4000)] | None = None
    tools: Annotated[list[AgentTool], Field(max_length=20)] = []
    context: Annotated[list[AgentContextItem], Field(max_length=200)] = []
    steps_left: Annotated[int, Field(ge=1, le=50)]
    context_window: ContextWindow = DEFAULT_CONTEXT_WINDOW
    parameters: InferenceParameters | None = None


class CodeFinding(_Model):
    """A problem in what was changed. Only ``high`` has to be solved before the change is used."""

    category: Literal["security", "quality", "architecture", "tests"]
    severity: Literal["high", "medium", "low"]
    path: Annotated[str, Field(min_length=1, max_length=400)] | None = None
    message: Annotated[str, Field(min_length=1, max_length=2000)]
    suggestion: Annotated[str, Field(min_length=1, max_length=2000)] | None = None


class ProposedReview(_Model):
    """Findings without a verdict: the Java side computes it, so the two cannot disagree."""

    summary: ShortText
    findings: Annotated[list[CodeFinding], Field(max_length=20)] = []


class ReviewerStepResult(_Model):
    """One step of the reviewer: tools to run before the next step, or the review. Never both."""

    tool_calls: Annotated[list[ToolCall], Field(max_length=MAX_TOOL_CALLS)] = []
    review: ProposedReview | None = None

    @model_validator(mode="after")
    def _one_outcome(self) -> "ReviewerStepResult":
        if bool(self.tool_calls) == (self.review is not None):
            raise ValueError("answer with tool_calls or with a review, exactly one of them")
        return self


class Diagnosis(_Model):
    """No correction means that changing files of the project does not solve the failure."""

    cause: ShortText
    correction: ProposedStep | None = None


class DebuggerStepResult(_Model):
    """One step of the debugger: tools to run before the next step, or the diagnosis. Never both."""

    tool_calls: Annotated[list[ToolCall], Field(max_length=MAX_TOOL_CALLS)] = []
    diagnosis: Diagnosis | None = None

    @model_validator(mode="after")
    def _one_outcome(self) -> "DebuggerStepResult":
        if bool(self.tool_calls) == (self.diagnosis is not None):
            raise ValueError("answer with tool_calls or with a diagnosis, exactly one of them")
        return self


class DocumenterStepResult(_Model):
    """One step of the documenter: tools to run before the next step, or the changes."""

    tool_calls: Annotated[list[ToolCall], Field(max_length=MAX_TOOL_CALLS)] = []
    change_set: ProposedChangeSet | None = None

    @model_validator(mode="after")
    def _one_outcome(self) -> "DocumenterStepResult":
        if bool(self.tool_calls) == (self.change_set is not None):
            raise ValueError("answer with tool_calls or with a change_set, exactly one of them")
        return self


class MemoryNotesRequest(_Model):
    operation_id: UUID
    model: ModelName
    project_name: Annotated[str, Field(min_length=1, max_length=100)]
    request: Annotated[str, Field(min_length=1, max_length=8000)]
    context: Annotated[list[AgentContextItem], Field(max_length=200)] = []
    context_window: ContextWindow = DEFAULT_CONTEXT_WINDOW
    parameters: InferenceParameters | None = None


class ProposedNote(_Model):
    category: Literal["decision", "architecture", "context", "problem"]
    title: Annotated[str, Field(min_length=1, max_length=200)]
    body: ShortText


class MemoryNotesResult(_Model):
    """No note is an answer too: most tasks leave little worth keeping."""

    notes: Annotated[list[ProposedNote], Field(max_length=3)] = []


# ---------- Streaming events (NDJSON) ----------


class Provenance(_Model):
    provider: str
    model: str
    parameters: dict[str, Any] | None = None
    prompt_version: str
    result_schema_version: str
    metrics: InferenceMetrics | None = None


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
