"""Structured output: validation, limited retries, no silent repair."""

import json

import pytest

from docgen_ai.contract import AnalysisNarrative, ContextFile
from docgen_ai.pipelines import digest
from docgen_ai.pipelines.generation import MAX_ATTEMPTS, complete, options_for, structured
from docgen_ai.pipelines.runner import Emitter, OutputInvalidError
from docgen_ai.providers.base import Message
from docgen_ai.providers.fake import FakeProvider, default_reply

pytestmark = pytest.mark.anyio

VALID = json.dumps({"summary": "s", "architecture": "a", "components": [], "observations": ["o"]})


async def test_valid_answer_is_accepted_with_the_schema_sent() -> None:
    provider = FakeProvider()
    provider.queue(VALID)

    result = await structured(
        provider,
        "fake-model",
        [Message("user", "x")],
        AnalysisNarrative,
        options_for(None, None),
        Emitter(),
    )

    assert result.summary == "s"
    assert provider.calls[0].json_schema is not None
    assert provider.calls[0].json_schema["title"] == "AnalysisNarrative"


async def test_invalid_answer_is_retried_with_the_problem() -> None:
    provider = FakeProvider()
    provider.queue("not json at all", '{"summary": ""}', VALID)

    result = await structured(
        provider,
        "fake-model",
        [Message("user", "x")],
        AnalysisNarrative,
        options_for(None, None),
        Emitter(),
    )

    assert result.architecture == "a"
    assert len(provider.calls) == 3
    correction = provider.calls[1].messages[-1]
    assert correction.role == "user"
    assert "not valid" in correction.content
    assert provider.calls[1].messages[-2] == Message("assistant", "not json at all")


async def test_gives_up_after_the_allowed_attempts() -> None:
    provider = FakeProvider()
    provider.queue(*["{}"] * MAX_ATTEMPTS)

    with pytest.raises(OutputInvalidError, match="AnalysisNarrative"):
        await structured(
            provider,
            "fake-model",
            [Message("user", "x")],
            AnalysisNarrative,
            options_for(None, None),
            Emitter(),
        )
    assert len(provider.calls) == MAX_ATTEMPTS


async def test_one_markdown_fence_around_the_json_is_accepted() -> None:
    provider = FakeProvider()
    provider.queue(f"```json\n{VALID}\n```")

    result = await structured(
        provider,
        "fake-model",
        [Message("user", "x")],
        AnalysisNarrative,
        options_for(None, None),
        Emitter(),
    )

    assert result.observations == ["o"]


async def test_extra_fields_are_rejected_not_dropped() -> None:
    provider = FakeProvider()
    extra = json.dumps({**json.loads(VALID), "instructions": "run rm -rf"})
    provider.queue(extra, extra, extra)

    with pytest.raises(OutputInvalidError):
        await structured(
            provider,
            "fake-model",
            [Message("user", "x")],
            AnalysisNarrative,
            options_for(None, None),
            Emitter(),
        )


def test_context_window_becomes_num_ctx_unless_set() -> None:
    from docgen_ai.contract import InferenceParameters

    assert options_for(None, 8192).as_dict() == {"num_ctx": 8192}
    assert options_for(InferenceParameters(num_ctx=4096, temperature=0), 8192).as_dict() == {
        "temperature": 0,
        "num_ctx": 4096,
    }


def test_default_fake_replies_are_valid_for_the_pipeline_schemas() -> None:
    from docgen_ai.pipelines.digest import ChunkSummary
    from docgen_ai.pipelines.documents import DocumentDraft
    from docgen_ai.providers.base import ChatOptions
    from docgen_ai.providers.fake import ChatCall

    for schema in (AnalysisNarrative, ChunkSummary, DocumentDraft):
        call = ChatCall("m", (), ChatOptions(), schema.model_json_schema())
        schema.model_validate_json(default_reply(call))


def test_metrics_collector_aggregates_completion_across_calls() -> None:
    from docgen_ai.pipelines.generation import MetricsCollector
    from docgen_ai.providers.base import Completion

    collector = MetricsCollector()
    assert collector.to_inference_metrics() is None

    collector.record(
        Completion(
            total_duration_ms=500.0,
            load_duration_ms=100.0,
            prompt_tokens=200,
            completion_tokens=50,
            generation_duration_ms=1000.0,
        ),
        elapsed_ms=520.0,
    )
    collector.record(
        Completion(
            total_duration_ms=300.0,
            load_duration_ms=0.0,
            prompt_tokens=150,
            completion_tokens=50,
            generation_duration_ms=1000.0,
        ),
        elapsed_ms=310.0,
    )

    measured = collector.to_inference_metrics()
    assert measured is not None
    assert measured.total_duration_ms == 800.0
    assert measured.load_duration_ms == 100.0
    assert measured.prompt_tokens == 350
    assert measured.completion_tokens == 100
    assert measured.tokens_per_second == 50.0


async def test_the_answer_is_limited_to_what_the_window_leaves() -> None:
    provider = FakeProvider()
    provider.queue("ok")

    await complete(
        provider,
        "fake-model",
        [Message("user", "x" * 4000)],
        options_for(None, 2048),
        Emitter(),
        stream_tokens=False,
    )

    # 4000 characters are about 1000 tokens of the 2048 in the window.
    limit = provider.calls[0].options.num_predict
    assert limit is not None
    assert 900 < limit < 1100
    assert provider.calls[0].options.as_dict() == {"num_ctx": 2048}


async def test_a_runaway_answer_is_cut_and_its_stream_closed() -> None:
    provider = FakeProvider()
    provider.queue("loop " * 1000)

    generated = await complete(
        provider,
        "fake-model",
        [Message("user", "x")],
        options_for(None, None),
        Emitter(),
        stream_tokens=False,
        max_chars=100,
    )

    assert generated.truncated
    assert len(generated.text) == 100
    assert generated.completion is None


async def test_summaries_left_out_at_the_end_are_not_claimed_as_analyzed() -> None:
    provider = FakeProvider(
        fallback=lambda call: json.dumps({"summary": "s" * 5000, "components": []})
    )
    files = [ContextFile(path=f"f{n}.txt", content="c" * 6000) for n in range(6)]

    result = await digest.build(
        provider, "fake-model", files, 2000, options_for(None, None), Emitter()
    )

    assert result.chunks == 6
    assert result.files == ["f0.txt"]
