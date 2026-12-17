"""Technical report of a project (EP06-T04, EP06-T05).

Facts come from the deterministic analyzers; the model only writes the narrative, from the facts
and the files (or their summaries when the files do not fit the context window).
"""

from docgen_ai.analyzers import extract_facts
from docgen_ai.contract import (
    AnalysisNarrative,
    CodeAnalysisRequest,
    CodeAnalysisResult,
    Provenance,
)
from docgen_ai.pipelines import context, digest
from docgen_ai.pipelines.generation import MetricsCollector, options_for, structured
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import CHUNK_SUMMARY, CODE_ANALYSIS
from docgen_ai.providers.base import Message, ModelProvider


async def run(
    request: CodeAnalysisRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[CodeAnalysisResult, Provenance]:
    emitter.progress("extracting_facts")
    files = request.context.files
    facts = extract_facts(files)
    options = options_for(request.parameters, request.context_window)
    facts_text = digest.facts_block(facts)
    budget = max(
        context.input_budget(request.context_window) - context.estimate_tokens(facts_text), 256
    )
    collector = MetricsCollector()
    project = await digest.build(
        provider, request.model, files, budget, options, emitter, collector=collector
    )

    messages = [
        Message("system", CODE_ANALYSIS.system),
        Message(
            "user",
            f'Project name: "{context.as_data_line(request.project_name)}"\n\n{facts_text}\n\n'
            f"Boundary marker: {project.marker}\n"
            + (
                "Project files:\n\n"
                if project.chunks == 1
                else f"The files were too large for one request; these are summaries of "
                f"{project.chunks} parts:\n\n"
            )
            + project.text
            + "\n\nWrite the technical report: a short summary, the architecture, the main "
            "components with their paths, and observations (risks, gaps, missing tests or docs).",
        ),
    ]
    narrative = await structured(
        provider, request.model, messages, AnalysisNarrative, options, emitter, collector=collector
    )
    result = CodeAnalysisResult(
        facts=facts, narrative=narrative, analyzed_files=project.files, chunks=project.chunks
    )
    prompt_version = CODE_ANALYSIS.id
    if project.chunks > 1:
        prompt_version += f"+{CHUNK_SUMMARY.id}"
    provenance = Provenance(
        provider=provider.name,
        model=request.model,
        parameters=options.as_dict() or None,
        prompt_version=prompt_version,
        result_schema_version="1",
        metrics=collector.to_inference_metrics(),
    )
    return result, provenance
