"""One step of the executor agent (contract 1.6, D-48): tool calls, or a change set.

The change set is a proposal. Nothing is written here or because of what is returned here: the
Java application checks it against the real files, shows it to the developer as a diff and writes
it only once approved.

The model proposes edits, not whole files: it reads files with their secrets replaced by
``[REDACTED]``, and a file written back whole would put that text in the place of the secret.
"""

from pydantic import BaseModel, ConfigDict

from docgen_ai.contract import (
    ExecutorStepRequest,
    ExecutorStepResult,
    ProposedChangeSet,
    Provenance,
)
from docgen_ai.pipelines import agent_step, context
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import EXECUTOR
from docgen_ai.providers.base import ModelProvider

OUTCOME = "the change set"


class FinalChangeSet(BaseModel):
    """What the model may answer on the last step."""

    model_config = ConfigDict(extra="forbid", frozen=True)

    change_set: ProposedChangeSet


def fixed_texts(request: ExecutorStepRequest) -> list[str]:
    step = request.step
    return [
        request.request,
        request.feedback or "",
        step.title,
        step.description,
        *step.files,
    ]


def work(request: ExecutorStepRequest) -> list[str]:
    project = context.as_data_line(request.project_name)
    step = request.step
    lines = [f"Title: {step.title}", f"What to do: {step.description}"]
    if step.files:
        lines.append("Files: " + ", ".join(context.as_data_line(path) for path in step.files))
    parts = [
        f'Project: "{project}"',
        f"The developer's request, for reference:\n{request.request}",
        f"Your step, number {request.step_number} of {request.total_steps} of the plan the "
        "developer approved:\n" + "\n".join(lines),
    ]
    if request.feedback is not None:
        parts.append(
            "The developer rejected your previous change set for this step with this comment. "
            f"Propose another one that answers it:\n{request.feedback}"
        )
    return parts


async def run(
    request: ExecutorStepRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[ExecutorStepResult, Provenance]:
    if agent_step.is_last(request):
        final, provenance = await agent_step.run(
            request,
            provider,
            emitter,
            instructions=EXECUTOR,
            fixed=fixed_texts(request),
            work=work(request),
            outcome=OUTCOME,
            schema=FinalChangeSet,
        )
        return ExecutorStepResult(change_set=final.change_set), provenance
    return await agent_step.run(
        request,
        provider,
        emitter,
        instructions=EXECUTOR,
        fixed=fixed_texts(request),
        work=work(request),
        outcome=OUTCOME,
        schema=ExecutorStepResult,
    )
