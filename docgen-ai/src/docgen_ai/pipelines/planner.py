"""One step of the planner agent (contract 1.5): tool calls, or the finished plan."""

from pydantic import BaseModel, ConfigDict

from docgen_ai.contract import PlannerStepRequest, PlannerStepResult, ProposedPlan, Provenance
from docgen_ai.pipelines import agent_step, context
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import PLANNER
from docgen_ai.providers.base import ModelProvider

OUTCOME = "the plan"


class FinalPlan(BaseModel):
    """What the model may answer on the last step."""

    model_config = ConfigDict(extra="forbid", frozen=True)

    plan: ProposedPlan


def fixed_texts(request: PlannerStepRequest) -> list[str]:
    return [request.request, request.feedback or ""]


def work(request: PlannerStepRequest) -> list[str]:
    project = context.as_data_line(request.project_name)
    parts = [f'Project: "{project}"', f"The developer's request:\n{request.request}"]
    if request.feedback is not None:
        parts.append(
            'The developer rejected the previous plan (item of kind "plan") with this comment. '
            f"Write a new plan that answers it:\n{request.feedback}"
        )
    return parts


async def run(
    request: PlannerStepRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[PlannerStepResult, Provenance]:
    if agent_step.is_last(request):
        final, provenance = await agent_step.run(
            request,
            provider,
            emitter,
            instructions=PLANNER,
            fixed=fixed_texts(request),
            work=work(request),
            outcome=OUTCOME,
            schema=FinalPlan,
        )
        return PlannerStepResult(plan=final.plan), provenance
    return await agent_step.run(
        request,
        provider,
        emitter,
        instructions=PLANNER,
        fixed=fixed_texts(request),
        work=work(request),
        outcome=OUTCOME,
        schema=PlannerStepResult,
    )
