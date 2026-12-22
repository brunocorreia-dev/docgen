"""One step of the planner agent (contract 1.5, D-37 and D-47).

The agent's loop runs in the Java application. The engine keeps nothing between steps: each call
brings the request, what was gathered so far and how many steps are left, and returns either tool
calls or the finished plan. The engine never runs a tool, and does not decide which are allowed:
it reports what the model asked for, and the Java side checks it against the agent's policy.

On the last step the model gets a schema with only the plan in it, so a model that would rather
keep looking around has no way to say so.

Everything gathered from the repository, the memory and the tools is framed as data, one block per
item between boundaries with a random marker. A context that does not fit the window is refused:
the provider would cut the prompt from the start, dropping the rules of the system message.
"""

from pydantic import BaseModel, ConfigDict

from docgen_ai.contract import (
    AgentContextItem,
    PlannerStepRequest,
    PlannerStepResult,
    ProposedPlan,
    Provenance,
)
from docgen_ai.pipelines import context
from docgen_ai.pipelines.generation import MetricsCollector, options_for, structured
from docgen_ai.pipelines.runner import Emitter, InputTooLargeError
from docgen_ai.prompts import PLANNER
from docgen_ai.providers.base import Message, ModelProvider

# Tokens the boundary lines of one item take. Part of the contract: the Java side fits the context
# with the same formula, so what it sends is never refused here.
ITEM_TOKENS = 24


class FinalPlan(BaseModel):
    """What the model may answer on the last step."""

    model_config = ConfigDict(extra="forbid", frozen=True)

    plan: ProposedPlan


def needed_tokens(request: PlannerStepRequest) -> int:
    fixed = [request.request, request.feedback or ""]
    tools = [f"{tool.name}{tool.description}" for tool in request.tools]
    items = sum(
        context.estimate_tokens(item.title) + context.estimate_tokens(item.content) + ITEM_TOKENS
        for item in request.context
    )
    return sum(context.estimate_tokens(text) for text in fixed + tools) + items


def render_item(item: AgentContextItem, marker: str) -> str:
    closing = f"<<<END {marker}>>>"
    content = item.content.replace(closing, "<<<END (removed)>>>")
    title = context.as_data_line(item.title)
    return f'<<<ITEM {marker} kind="{item.kind}" title="{title}">>>\n{content}\n{closing}'


def prompt(request: PlannerStepRequest, marker: str) -> str:
    project = context.as_data_line(request.project_name)
    parts = [f'Project: "{project}"', f"The developer's request:\n{request.request}"]
    if request.feedback is not None:
        parts.append(
            'The developer rejected the previous plan (item of kind "plan") with this comment. '
            f"Write a new plan that answers it:\n{request.feedback}"
        )
    if request.steps_left > 1 and request.tools:
        tools = "\n".join(f"- {tool.name}: {tool.description}" for tool in request.tools)
        parts.append(f"Tools you may call:\n{tools}")
        parts.append(f"Steps left, this one included: {request.steps_left}.")
    else:
        parts.append("This is the last step: answer with the plan, using what you already have.")
    parts.append(f"Boundary marker: {marker}")
    if request.context:
        parts.append("\n\n".join(render_item(item, marker) for item in request.context))
    else:
        parts.append("There are no items.")
    return "\n\n".join(parts)


async def run(
    request: PlannerStepRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[PlannerStepResult, Provenance]:
    emitter.progress("preparing")
    needed = needed_tokens(request)
    budget = context.input_budget(request.context_window)
    if needed > budget:
        raise InputTooLargeError(
            f"the step needs about {needed} tokens and the context window leaves {budget}: "
            "send less context or use a model with a larger context window"
        )
    options = options_for(request.parameters, request.context_window)
    messages = [
        Message("system", PLANNER.system),
        Message("user", prompt(request, context.new_marker())),
    ]
    collector = MetricsCollector()
    if request.steps_left > 1 and request.tools:
        result = await structured(
            provider,
            request.model,
            messages,
            PlannerStepResult,
            options,
            emitter,
            collector=collector,
        )
    else:
        final = await structured(
            provider, request.model, messages, FinalPlan, options, emitter, collector=collector
        )
        result = PlannerStepResult(plan=final.plan)
    provenance = Provenance(
        provider=provider.name,
        model=request.model,
        parameters=options.as_dict() or None,
        prompt_version=PLANNER.id,
        result_schema_version="1",
        metrics=collector.to_inference_metrics(),
    )
    return result, provenance
