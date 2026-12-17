"""Short generation that measures a model on this machine (EP04-T06).

Metrics come from the provider's own report. ``total_duration_ms`` falls back to the engine's
wall-clock measurement of the call when the provider does not report it; every other value the
provider did not report is left out, never estimated.
"""

import time

from docgen_ai.contract import (
    InferenceMetrics,
    InferenceTestRequest,
    InferenceTestResult,
    Provenance,
)
from docgen_ai.pipelines.generation import complete, options_for
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import INFERENCE_TEST, INFERENCE_TEST_DEFAULT_PROMPT
from docgen_ai.providers.base import Completion, Message, ModelProvider


async def run(
    request: InferenceTestRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[InferenceTestResult, Provenance]:
    options = options_for(request.parameters, None)
    messages = [
        Message("system", INFERENCE_TEST.system),
        Message("user", request.prompt or INFERENCE_TEST_DEFAULT_PROMPT),
    ]
    emitter.progress("generating")
    started = time.perf_counter()
    generated = await complete(
        provider, request.model, messages, options, emitter, stream_tokens=True
    )
    elapsed_ms = (time.perf_counter() - started) * 1000
    measured = metrics(generated.completion, elapsed_ms)
    result = InferenceTestResult(text=generated.text, metrics=measured)
    provenance = Provenance(
        provider=provider.name,
        model=request.model,
        parameters=options.as_dict() or None,
        prompt_version=INFERENCE_TEST.id,
        result_schema_version="1",
        metrics=measured,
    )
    return result, provenance


def metrics(completion: Completion | None, elapsed_ms: float) -> InferenceMetrics:
    completion = completion or Completion()
    tokens_per_second = None
    if completion.completion_tokens is not None and completion.generation_duration_ms:
        tokens_per_second = completion.completion_tokens / (
            completion.generation_duration_ms / 1000
        )
    return InferenceMetrics(
        total_duration_ms=round(
            completion.total_duration_ms
            if completion.total_duration_ms is not None
            else elapsed_ms,
            1,
        ),
        load_duration_ms=_round(completion.load_duration_ms),
        prompt_tokens=completion.prompt_tokens,
        completion_tokens=completion.completion_tokens,
        tokens_per_second=_round(tokens_per_second),
    )


def _round(value: float | None) -> float | None:
    return None if value is None else round(value, 1)
