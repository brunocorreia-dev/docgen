"""Review of a project's requirements (EP-13, contract 1.3).

The model returns findings as validated structured output. Requirement codes it cites are kept
only when they exist in the request, so a finding never points at an invented requirement.

Requirements are written by people but may be pasted from anywhere, so they are framed like
repository files: one block each between boundaries with a random marker, the title kept on its
own line, and the project name quoted as data. The whole list must fit the context window: a
review of part of the requirements would miss inconsistencies with the rest, and a prompt larger
than the window would be cut by the provider from the start, dropping the rules of the system
message. A list that does not fit is refused with a message that says so.
"""

from docgen_ai.contract import (
    Provenance,
    RequirementItem,
    RequirementsReviewRequest,
    RequirementsReviewResult,
    ReviewFinding,
)
from docgen_ai.pipelines import context
from docgen_ai.pipelines.generation import MetricsCollector, options_for, structured
from docgen_ai.pipelines.runner import Emitter, InputTooLargeError
from docgen_ai.prompts import REQUIREMENTS_REVIEW
from docgen_ai.providers.base import Message, ModelProvider


def render(requirements: list[RequirementItem], marker: str) -> str:
    closing = f"<<<END {marker}>>>"
    blocks = []
    for item in requirements:
        title = context.as_data_line(item.title).replace(closing, "<<<END (removed)>>>")
        description = item.description.replace(closing, "<<<END (removed)>>>")
        blocks.append(
            f'<<<REQUIREMENT {marker} code="{item.code}">>>\n'
            f"Title: {title}\n"
            f"Category: {item.category}; priority: {item.priority}; status: {item.status}\n"
            f"{description}\n"
            f"{closing}"
        )
    return "\n\n".join(blocks)


async def run(
    request: RequirementsReviewRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[RequirementsReviewResult, Provenance]:
    emitter.progress("preparing")
    marker = context.new_marker()
    options = options_for(request.parameters, request.context_window)
    rendered = render(request.requirements, marker)
    needed = context.estimate_tokens(rendered)
    budget = context.input_budget(request.context_window)
    if needed > budget:
        raise InputTooLargeError(
            f"the {len(request.requirements)} requirements need about {needed} tokens and the "
            f"context window leaves {budget}: review fewer requirements or use a model with a "
            "larger context window"
        )
    project = context.as_data_line(request.project_name)
    messages = [
        Message("system", REQUIREMENTS_REVIEW.system),
        Message(
            "user",
            f'Review the requirements of the project "{project}".\n\n'
            f"Boundary marker: {marker}\n\n{rendered}",
        ),
    ]
    collector = MetricsCollector()
    review = await structured(
        provider,
        request.model,
        messages,
        RequirementsReviewResult,
        options,
        emitter,
        collector=collector,
    )
    known = {item.code for item in request.requirements}
    findings = [
        ReviewFinding(
            kind=finding.kind,
            requirements=[code for code in finding.requirements if code in known],
            description=finding.description,
            suggested_requirement=finding.suggested_requirement,
        )
        for finding in review.findings
    ]
    result = RequirementsReviewResult(summary=review.summary, findings=findings)
    provenance = Provenance(
        provider=provider.name,
        model=request.model,
        parameters=options.as_dict() or None,
        prompt_version=REQUIREMENTS_REVIEW.id,
        result_schema_version="1",
        metrics=collector.to_inference_metrics(),
    )
    return result, provenance
