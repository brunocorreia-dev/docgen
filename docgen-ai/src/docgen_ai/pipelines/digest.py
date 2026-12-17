"""The project as the model sees it: the files themselves, or summaries when they do not fit.

When the files fit the input budget they go to the model as they are. Otherwise they are split
into groups that fit, each group is summarized (map) and the summaries replace the files; if the
summaries are still too large they are summarized again (reduce) until they fit.
"""

import json
from collections.abc import Sequence
from dataclasses import dataclass

from pydantic import Field

from docgen_ai.contract import ContextFile, ProjectFacts, _Model
from docgen_ai.pipelines import context
from docgen_ai.pipelines.generation import MetricsCollector, structured
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import CHUNK_SUMMARY
from docgen_ai.providers.base import ChatOptions, Message, ModelProvider

MAX_REDUCE_ROUNDS = 4


class SummaryComponent(_Model):
    name: str = Field(min_length=1, max_length=200)
    description: str = Field(min_length=1, max_length=2000)


class ChunkSummary(_Model):
    """Structured output of the map step; internal to the engine, not part of the contract."""

    summary: str = Field(min_length=1, max_length=6000)
    components: list[SummaryComponent] = Field(max_length=30)


@dataclass(frozen=True)
class Digest:
    text: str
    """What goes into the final prompt: rendered files, or rendered summaries."""
    chunks: int
    """Groups the files were split into (1 when they fit)."""
    files: list[str]
    """Every file whose content contributed."""
    marker: str


def facts_block(facts: ProjectFacts) -> str:
    return "Facts extracted by the analyzers (verified):\n" + json.dumps(
        facts.model_dump(mode="json", exclude_none=True), ensure_ascii=False
    )


async def build(
    provider: ModelProvider,
    model: str,
    files: Sequence[ContextFile],
    budget: int,
    options: ChatOptions,
    emitter: Emitter,
    *,
    collector: MetricsCollector | None = None,
) -> Digest:
    marker = context.new_marker()
    paths = list(dict.fromkeys(file.path for file in files))
    pieces = context.pieces(files, budget)
    if context.fits(pieces, budget):
        return Digest(context.render(pieces, marker), 1, paths, marker)

    groups = context.group(pieces, budget)
    # Each summary remembers the files it was made from, so that ``Digest.files`` names only the
    # files that still contribute if summaries have to be left out at the end (T-20).
    summaries: list[context.Piece] = []
    sources: list[set[str]] = []
    for index, group in enumerate(groups, start=1):
        emitter.progress("summarizing", (index - 1) * 100 / len(groups))
        summary = await _summarize(
            provider, model, context.render(group, marker), marker, options, emitter, collector
        )
        label = ", ".join(dict.fromkeys(piece.path for piece in group))
        summaries.append(context.Piece(f"summary {index}: {label[:300]}", _summary_text(summary)))
        sources.append({piece.path for piece in group})

    rounds = 0
    while not context.fits(summaries, budget) and rounds < MAX_REDUCE_ROUNDS:
        rounds += 1
        reduced: list[context.Piece] = []
        reduced_sources: list[set[str]] = []
        position = 0
        batches = context.group(summaries, budget)
        for index, batch in enumerate(batches, start=1):
            emitter.progress("combining_summaries", (index - 1) * 100 / len(batches))
            summary = await _summarize(
                provider, model, context.render(batch, marker), marker, options, emitter, collector
            )
            reduced.append(
                context.Piece(f"combined summary {rounds}.{index}", _summary_text(summary))
            )
            reduced_sources.append(set().union(*sources[position : position + len(batch)]))
            position += len(batch)
        summaries, sources = reduced, reduced_sources
    if not context.fits(summaries, budget):
        # Several reduce rounds could not shrink the text enough: keep what fits, in order.
        kept = 0
        used = 0
        for piece in summaries:
            if used + piece.tokens() > budget:
                break
            kept += 1
            used += piece.tokens()
        summaries, sources = summaries[:kept], sources[:kept]
        contributing = set().union(*sources)
        paths = [path for path in paths if path in contributing]
    return Digest(context.render(summaries, marker), len(groups), paths, marker)


async def _summarize(
    provider: ModelProvider,
    model: str,
    rendered: str,
    marker: str,
    options: ChatOptions,
    emitter: Emitter,
    collector: MetricsCollector | None = None,
) -> ChunkSummary:
    messages = [
        Message("system", CHUNK_SUMMARY.system),
        Message("user", f"Boundary marker: {marker}\n\nSummarize these files:\n\n{rendered}"),
    ]
    return await structured(
        provider,
        model,
        messages,
        ChunkSummary,
        options,
        emitter,
        stage="summarizing",
        collector=collector,
    )


def _summary_text(summary: ChunkSummary) -> str:
    lines = [summary.summary]
    lines.extend(f"- {c.name}: {c.description}" for c in summary.components)
    return "\n".join(lines)
