"""Calling the provider from a pipeline: plain text and validated structured output.

Structured output (ADR 0005): the JSON schema is sent to the provider, and the answer is always
validated with Pydantic here, whatever the provider promised. An invalid answer is sent back to
the model with the problem, up to ``MAX_ATTEMPTS`` calls in total; after that the pipeline fails
with ``OUTPUT_INVALID``. An answer is never "repaired" silently.
"""

from collections.abc import Sequence
from dataclasses import dataclass

from pydantic import BaseModel, ValidationError

from docgen_ai.contract import InferenceParameters
from docgen_ai.pipelines.runner import Emitter, OutputInvalidError
from docgen_ai.prompts import CORRECTION
from docgen_ai.providers.base import ChatOptions, Completion, Message, ModelProvider

MAX_ATTEMPTS = 3
MAX_ECHOED_ANSWER = 4000


def options_for(parameters: InferenceParameters | None, context_window: int | None) -> ChatOptions:
    """The request's parameters; the context window becomes ``num_ctx`` unless set explicitly."""
    parameters = parameters or InferenceParameters()
    return ChatOptions(
        temperature=parameters.temperature,
        num_ctx=parameters.num_ctx or context_window,
        seed=parameters.seed,
    )


@dataclass(frozen=True)
class Generated:
    text: str
    completion: Completion | None


async def complete(
    provider: ModelProvider,
    model: str,
    messages: Sequence[Message],
    options: ChatOptions,
    emitter: Emitter,
    *,
    stream_tokens: bool,
    json_schema: dict[str, object] | None = None,
) -> Generated:
    parts: list[str] = []
    completion: Completion | None = None
    async for chunk in provider.chat(model, messages, options, json_schema):
        parts.append(chunk.text)
        if stream_tokens:
            emitter.token(chunk.text)
        if chunk.completion is not None:
            completion = chunk.completion
    return Generated("".join(parts), completion)


async def structured[T: BaseModel](
    provider: ModelProvider,
    model: str,
    messages: Sequence[Message],
    schema: type[T],
    options: ChatOptions,
    emitter: Emitter,
    *,
    stage: str = "generating",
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
    """Location and type of the first problems; never the rejected values themselves."""
    problems = [
        f"{'.'.join(str(part) for part in item['loc']) or 'root'}: {item['type']}"
        for item in error.errors()[:3]
    ]
    return "; ".join(problems)
