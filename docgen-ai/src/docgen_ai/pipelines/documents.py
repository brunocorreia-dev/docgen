"""Drafts of README.md and ARCHITECTURE.md (EP07-T02, EP07-T03).

The model answers with a title and sections (validated structured output); the engine renders
the Markdown, so the document's shape does not depend on the model following formatting rules.
"""

import re

from pydantic import Field

from docgen_ai.analyzers import extract_facts
from docgen_ai.contract import DocumentRequest, DocumentResult, Provenance, _Model
from docgen_ai.pipelines import context, digest
from docgen_ai.pipelines.generation import MetricsCollector, options_for, structured
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import ARCHITECTURE, CHUNK_SUMMARY, README, Prompt
from docgen_ai.providers.base import Message, ModelProvider

_HEADING = re.compile(r"^#{1,6}\s+", re.MULTILINE)


class DraftSection(_Model):
    heading: str = Field(min_length=1, max_length=200)
    content: str = Field(min_length=1, max_length=20000)


class DocumentDraft(_Model):
    """Structured output of the model; internal to the engine, not part of the contract."""

    title: str = Field(min_length=1, max_length=200)
    sections: list[DraftSection] = Field(min_length=1, max_length=30)


PROMPTS: dict[str, Prompt] = {"readme": README, "architecture": ARCHITECTURE}
FILE_NAMES = {"readme": "README.md", "architecture": "ARCHITECTURE.md"}


def render_markdown(draft: DocumentDraft) -> str:
    """Title as the only level-1 heading, one level-2 heading per section."""
    lines = [f"# {_single_line(draft.title)}", ""]
    for section in draft.sections:
        lines.extend(
            [f"## {_single_line(section.heading)}", "", _demote(section.content.strip()), ""]
        )
    return "\n".join(lines)


def _single_line(text: str) -> str:
    return " ".join(_HEADING.sub("", text).split())


def _demote(content: str) -> str:
    """Headings inside a section move below level 2, so they cannot break the outline."""
    return re.sub(
        r"^(#{1,6})(\s+)",
        lambda m: "#" * min(len(m.group(1)) + 2, 6) + m.group(2),
        content,
        flags=re.MULTILINE,
    )


async def run(
    request: DocumentRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[DocumentResult, Provenance]:
    prompt = PROMPTS[request.kind]
    emitter.progress("extracting_facts")
    files = request.context.files
    facts_text = digest.facts_block(extract_facts(files))
    options = options_for(request.parameters, request.context_window)
    budget = max(
        context.input_budget(request.context_window) - context.estimate_tokens(facts_text), 256
    )
    collector = MetricsCollector()
    project = await digest.build(
        provider, request.model, files, budget, options, emitter, collector=collector
    )
    messages = [
        Message("system", prompt.system),
        Message(
            "user",
            f"Write {FILE_NAMES[request.kind]} for the project "
            f'"{context.as_data_line(request.project_name)}".\n\n'
            f"{facts_text}\n\nBoundary marker: {project.marker}\n"
            + (
                "Project files:\n\n"
                if project.chunks == 1
                else "Summaries of the project files:\n\n"
            )
            + project.text,
        ),
    ]
    draft = await structured(
        provider, request.model, messages, DocumentDraft, options, emitter, collector=collector
    )
    result = DocumentResult(
        kind=request.kind,
        title=_single_line(draft.title),
        markdown=render_markdown(draft),
        context_files=project.files,
    )
    prompt_version = prompt.id + (f"+{CHUNK_SUMMARY.id}" if project.chunks > 1 else "")
    provenance = Provenance(
        provider=provider.name,
        model=request.model,
        parameters=options.as_dict() or None,
        prompt_version=prompt_version,
        result_schema_version="1",
        metrics=collector.to_inference_metrics(),
    )
    return result, provenance
