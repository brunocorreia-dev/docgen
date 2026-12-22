"""One step of the documenter agent (contract 1.7, D-49): tool calls, or a change set.

The change set has the rules of the executor's. That it only touches documentation is checked by
the Java application, which knows the files of the project.
"""

from pydantic import BaseModel, ConfigDict

from docgen_ai.contract import AgentStepRequest, DocumenterStepResult, ProposedChangeSet, Provenance
from docgen_ai.pipelines import agent_step, context
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import DOCUMENTER
from docgen_ai.providers.base import ModelProvider

OUTCOME = "the change set"


class FinalDocumentation(BaseModel):
    """What the model may answer on the last step."""

    model_config = ConfigDict(extra="forbid", frozen=True)

    change_set: ProposedChangeSet


def fixed_texts(request: AgentStepRequest) -> list[str]:
    return [request.request, request.feedback or ""]


def work(request: AgentStepRequest) -> list[str]:
    project = context.as_data_line(request.project_name)
    parts = [
        f'Project: "{project}"',
        f"The developer's request:\n{request.request}",
        "Update the documentation to match what was changed to answer it. The changes are the "
        'items of kind "change".',
    ]
    if request.feedback is not None:
        parts.append(
            "The developer rejected your previous change set with this comment. Propose another "
            f"one that answers it:\n{request.feedback}"
        )
    return parts


async def run(
    request: AgentStepRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[DocumenterStepResult, Provenance]:
    return await agent_step.run_or_finish(
        request,
        provider,
        emitter,
        instructions=DOCUMENTER,
        fixed=fixed_texts(request),
        work=work(request),
        outcome=OUTCOME,
        answer=DocumenterStepResult,
        final=FinalDocumentation,
    )
