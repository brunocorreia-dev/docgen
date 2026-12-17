"""Review of a project's requirements (EP-13, contract 1.3).

The model returns findings as validated structured output. Requirement codes it cites are kept
only when they exist in the request, so a finding never points at an invented requirement.
"""

import secrets

from docgen_ai.contract import (
    Provenance,
    RequirementItem,
    RequirementsReviewRequest,
    RequirementsReviewResult,
    ReviewFinding,
)
from docgen_ai.pipelines.generation import MetricsCollector, options_for, structured
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import REQUIREMENTS_REVIEW
from docgen_ai.providers.base import Message, ModelProvider


def render(requirements: list[RequirementItem], marker: str) -> str:
    blocks = []
    for item in requirements:
        blocks.append(
            f'<<<REQUIREMENT {marker} code="{item.code}">>>\n'
            f"Title: {item.title}\n"
            f"Category: {item.category}; priority: {item.priority}; status: {item.status}\n"
            f"{item.description}\n"
            f"<<<END {marker}>>>"
        )
    return "\n\n".join(blocks)


async def run(
    request: RequirementsReviewRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[RequirementsReviewResult, Provenance]:
    emitter.progress("preparing")
    marker = secrets.token_hex(8)
    options = options_for(request.parameters, request.context_window)
    messages = [
        Message("system", REQUIREMENTS_REVIEW.system),
        Message(
            "user",
            f'Review the requirements of the project "{request.project_name}".\n\n'
            f"Boundary marker: {marker}\n\n{render(request.requirements, marker)}",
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
