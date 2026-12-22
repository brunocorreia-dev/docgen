"""Calling the provider from a pipeline: plain text and validated structured output.

Structured output (ADR 0005): the JSON schema is sent to the provider, and the answer is always
validated with Pydantic here, whatever the provider promised. An invalid answer is sent back to
the model with the problem, up to ``MAX_ATTEMPTS`` calls in total; after that the pipeline fails
with ``OUTPUT_INVALID``. An answer is never "repaired" silently.

Output limits: local models sometimes loop and repeat themselves forever. Every call asks the
provider for at most the tokens left in the context window (``num_predict``), and the engine stops
reading once an answer passes ``max_chars``, so neither the engine nor the Java application has
to hold an unbounded answer.
"""

import time
from collections.abc import Sequence
from dataclasses import dataclass, replace

from pydantic import BaseModel, ValidationError

from docgen_ai.contract import InferenceMetrics, InferenceParameters
from docgen_ai.pipelines import context
from docgen_ai.pipelines.runner import Emitter, OutputInvalidError
from docgen_ai.prompts import CORRECTION
from docgen_ai.providers.base import ChatOptions, Completion, Message, ModelProvider

MAX_ATTEMPTS = 3
MAX_ECHOED_ANSWER = 4000
# Largest answer kept from one call. The largest structured output of a pipeline (a document
# draft) stays well below it; an answer past it is a model stuck in a loop.
MAX_OUTPUT_CHARS = 400_000
# Tokens a model may generate when the context window is unknown (num_ctx not set).
DEFAULT_PREDICT_TOKENS = 4096
MIN_PREDICT_TOKENS = 256


class MetricsCollector:
    """Aggregates provider completion metrics across one or more calls in a pipeline."""

    def __init__(self) -> None:
        self._calls = 0
        self._total_duration_ms = 0.0
        self._load_duration_ms: float | None = None
        self._prompt_tokens: int | None = None
        self._completion_tokens: int | None = None
        self._generation_duration_ms: float | None = None

    def record(self, completion: Completion | None, elapsed_ms: float) -> None:
        self._calls += 1
        c = completion or Completion()
        self._total_duration_ms += (
            c.total_duration_ms if c.total_duration_ms is not None else elapsed_ms
        )
        if c.load_duration_ms is not None:
            self._load_duration_ms = (self._load_duration_ms or 0.0) + c.load_duration_ms
        if c.prompt_tokens is not None:
            self._prompt_tokens = (self._prompt_tokens or 0) + c.prompt_tokens
        if c.completion_tokens is not None:
            self._completion_tokens = (self._completion_tokens or 0) + c.completion_tokens
        if c.generation_duration_ms is not None:
            self._generation_duration_ms = (
                self._generation_duration_ms or 0.0
            ) + c.generation_duration_ms

    def to_inference_metrics(self) -> InferenceMetrics | None:
        if self._calls == 0:
            return None
        tokens_per_second = None
        if self._completion_tokens is not None and self._generation_duration_ms:
            tokens_per_second = self._completion_tokens / (self._generation_duration_ms / 1000)
        return InferenceMetrics(
            total_duration_ms=round(self._total_duration_ms, 1),
            load_duration_ms=(
                None if self._load_duration_ms is None else round(self._load_duration_ms, 1)
            ),
            prompt_tokens=self._prompt_tokens,
            completion_tokens=self._completion_tokens,
            tokens_per_second=(None if tokens_per_second is None else round(tokens_per_second, 1)),
        )


def options_for(parameters: InferenceParameters | None, context_window: int | None) -> ChatOptions:
    """The request's parameters; the context window becomes ``num_ctx`` unless set explicitly."""
    parameters = parameters or InferenceParameters()
    return ChatOptions(
        temperature=parameters.temperature,
        num_ctx=parameters.num_ctx or context_window,
        seed=parameters.seed,
    )


def predict_limit(messages: Sequence[Message], options: ChatOptions) -> int:
    """Tokens left for the answer once the prompt is in the window (an estimate, never below a
    small floor so that an underestimated prompt still gets an answer)."""
    if options.num_ctx is None:
        return DEFAULT_PREDICT_TOKENS
    prompt = sum(context.estimate_tokens(message.content) + 4 for message in messages)
    return max(options.num_ctx - prompt, MIN_PREDICT_TOKENS)


@dataclass(frozen=True)
class Generated:
    text: str
    completion: Completion | None
    truncated: bool = False
    """The answer passed ``max_chars`` and the rest was not read."""


async def complete(
    provider: ModelProvider,
    model: str,
    messages: Sequence[Message],
    options: ChatOptions,
    emitter: Emitter,
    *,
    stream_tokens: bool,
    json_schema: dict[str, object] | None = None,
    max_chars: int = MAX_OUTPUT_CHARS,
    collector: MetricsCollector | None = None,
) -> Generated:
    if options.num_predict is None:
        options = replace(options, num_predict=predict_limit(messages, options))
    parts: list[str] = []
    size = 0
    completion: Completion | None = None
    truncated = False
    started = time.perf_counter()
    chunks = provider.chat(model, messages, options, json_schema)
    try:
        async for chunk in chunks:
            text = chunk.text[: max_chars - size]
            parts.append(text)
            size += len(text)
            if stream_tokens:
                emitter.token(text)
            if chunk.completion is not None:
                completion = chunk.completion
            elif size >= max_chars:
                truncated = True
                break
    finally:
        # Leaving early closes the provider's stream (and its HTTP request) right away.
        close = getattr(chunks, "aclose", None)
        if close is not None:
            await close()
    if collector is not None:
        collector.record(completion, (time.perf_counter() - started) * 1000)
    return Generated("".join(parts), completion, truncated)


async def structured[T: BaseModel](
    provider: ModelProvider,
    model: str,
    messages: Sequence[Message],
    schema: type[T],
    options: ChatOptions,
    emitter: Emitter,
    *,
    stage: str = "generating",
    collector: MetricsCollector | None = None,
) -> T:
    json_schema = schema.model_json_schema()
    conversation = list(messages)
    problem = "no attempt made"
    for attempt in range(1, MAX_ATTEMPTS + 1):
        emitter.progress(stage if attempt == 1 else "retrying_invalid_output")
        generated = await complete(
            provider,
            model,
            conversation,
            options,
            emitter,
            stream_tokens=False,
            json_schema=json_schema,
            collector=collector,
        )
        emitter.progress("validating")
        try:
            return schema.model_validate_json(_strip_fence(generated.text))
        except ValidationError as error:
            problem = _describe(error)
        conversation = [
            *conversation,
            Message("assistant", generated.text[:MAX_ECHOED_ANSWER]),
            Message("user", CORRECTION.format(problem=problem)),
        ]
    raise OutputInvalidError(
        f"model answer did not match {schema.__name__} after {MAX_ATTEMPTS} attempts: {problem}"
    )


def _strip_fence(text: str) -> str:
    """Accepts JSON wrapped in one Markdown code fence, a common model habit; nothing else."""
    stripped = text.strip()
    if stripped.startswith("```") and stripped.endswith("```"):
        body = stripped[3:-3]
        newline = body.find("\n")
        return body[newline + 1 :] if newline >= 0 else body
    return stripped


def _describe(error: ValidationError) -> str:
    """Location and type of the first problems; never the rejected values themselves.

    A ``value_error`` is a rule of the contract's own validators, whose messages hold no value: the
    message is what tells the model which rule it broke.
    """
    problems = []
    for item in error.errors()[:3]:
        where = ".".join(str(part) for part in item["loc"]) or "root"
        what = str(item["ctx"]["error"]) if item["type"] == "value_error" else item["type"]
        problems.append(f"{where}: {what}")
    return "; ".join(problems)
