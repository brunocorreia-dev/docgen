"""What a model provider offers the pipelines (ADR 0005).

Pipelines depend on ``ModelProvider`` only. ``OllamaProvider`` talks to the local Ollama;
``FakeProvider`` answers from a script and is used by the tests and by the end-to-end tests of the
Java application.
"""

from collections.abc import AsyncIterator, Mapping, Sequence
from dataclasses import dataclass, field
from typing import Any, Literal, Protocol

from docgen_ai.contract import ErrorCode, ModelDetails, ModelInfo, ProviderStatus


class ProviderError(Exception):
    """A failure the pipelines report with a contract error code. The message is safe to show."""

    code = ErrorCode.PROVIDER_UNAVAILABLE

    def __init__(self, message: str) -> None:
        super().__init__(message)
        self.message = message


class ProviderUnavailableError(ProviderError):
    code = ErrorCode.PROVIDER_UNAVAILABLE


class ModelNotFoundError(ProviderError):
    code = ErrorCode.MODEL_NOT_FOUND


class ProviderTimeoutError(ProviderError):
    code = ErrorCode.TIMEOUT


@dataclass(frozen=True)
class Message:
    role: Literal["system", "user", "assistant"]
    content: str


@dataclass(frozen=True)
class Completion:
    """Measurements the provider reported at the end of a generation; ``None`` when not reported."""

    total_duration_ms: float | None = None
    load_duration_ms: float | None = None
    prompt_tokens: int | None = None
    completion_tokens: int | None = None
    generation_duration_ms: float | None = None


@dataclass(frozen=True)
class ChatChunk:
    """A piece of generated text; the last chunk of a generation carries ``completion``."""

    text: str
    completion: Completion | None = None


@dataclass(frozen=True)
class PullProgress:
    status: str
    total: int | None = None
    completed: int | None = None


@dataclass(frozen=True)
class ChatOptions:
    """Inference options forwarded to the provider; ``None`` keeps the provider default."""

    temperature: float | None = None
    num_ctx: int | None = None
    seed: int | None = None
    num_predict: int | None = None
    """Most tokens to generate; a safety limit set by the engine, not a user parameter."""
    extra: Mapping[str, Any] = field(default_factory=dict)

    def as_dict(self) -> dict[str, Any]:
        """The user-visible parameters, recorded in the provenance of a result."""
        values = {"temperature": self.temperature, "num_ctx": self.num_ctx, "seed": self.seed}
        return {key: value for key, value in values.items() if value is not None}

    def provider_options(self) -> dict[str, Any]:
        """What the provider receives: the parameters plus the engine's output limit."""
        values = self.as_dict()
        if self.num_predict is not None:
            values["num_predict"] = self.num_predict
        return values


class ModelProvider(Protocol):
    @property
    def name(self) -> str: ...

    async def status(self) -> ProviderStatus: ...

    async def list_models(self) -> list[ModelInfo]: ...

    async def model_details(self, name: str) -> ModelDetails: ...

    async def delete_model(self, name: str) -> None: ...

    def pull_model(self, name: str) -> AsyncIterator[PullProgress]: ...

    def chat(
        self,
        model: str,
        messages: Sequence[Message],
        options: ChatOptions,
        json_schema: Mapping[str, Any] | None = None,
    ) -> AsyncIterator[ChatChunk]:
        """Streams the reply. With ``json_schema`` the provider is asked for JSON of that shape;
        the caller still validates it (the provider's promise is not trusted)."""
        ...

    async def aclose(self) -> None: ...
