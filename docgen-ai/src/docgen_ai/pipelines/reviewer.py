"""One step of the reviewer agent (contract 1.7, D-49): tool calls, or a review.

The model reports findings and gives no verdict. The Java application computes it from them, so a
review cannot say that all is well above a serious problem.
"""

from pydantic import BaseModel, ConfigDict

from docgen_ai.contract import AgentStepRequest, ProposedReview, Provenance, ReviewerStepResult
from docgen_ai.pipelines import agent_step, context
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import REVIEWER
from docgen_ai.providers.base import ModelProvider

OUTCOME = "the review"


class FinalReview(BaseModel):
    """What the model may answer on the last step."""

    model_config = ConfigDict(extra="forbid", frozen=True)

    review: ProposedReview


def fixed_texts(request: AgentStepRequest) -> list[str]:
    return [request.request]


def work(request: AgentStepRequest) -> list[str]:
    project = context.as_data_line(request.project_name)
    return [
        f'Project: "{project}"',
        f"The developer's request:\n{request.request}",
        'Review what was changed to answer it. The changes are the items of kind "change".',
    ]


async def run(
    request: AgentStepRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[ReviewerStepResult, Provenance]:
    return await agent_step.run_or_finish(
        request,
        provider,
        emitter,
        instructions=REVIEWER,
        fixed=fixed_texts(request),
        work=work(request),
        outcome=OUTCOME,
        answer=ReviewerStepResult,
        final=FinalReview,
    )
