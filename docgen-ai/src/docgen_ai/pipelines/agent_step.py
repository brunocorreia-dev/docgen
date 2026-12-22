"""What every agent step has in common (D-37, D-47 to D-49).

An agent's loop runs in the Java application. The engine keeps nothing between steps: each call
brings the agent's work, what was gathered so far and how many steps are left, and returns either
tool calls or the outcome of the work. The engine never runs a tool, and does not decide which are
allowed: it reports what the model asked for, and the Java side checks it against the agent's
policy.

On the last step the model gets a schema with only the outcome in it, so a model that would rather
keep looking around has no way to say so.

Everything gathered from the repository, the memory and the tools is framed as data, one block per
item between boundaries with a random marker. A context that does not fit the window is refused:
the provider would cut the prompt from the start, dropping the rules of the system message.
"""

from collections.abc import Iterable, Sequence
from typing import Protocol
from uuid import UUID

from pydantic import BaseModel

from docgen_ai.contract import (
    AgentContextItem,
    AgentTool,
    InferenceParameters,
    Provenance,
)
from docgen_ai.pipelines import context
from docgen_ai.pipelines.generation import MetricsCollector, options_for, structured
from docgen_ai.pipelines.runner import Emitter, InputTooLargeError
from docgen_ai.prompts import Prompt
from docgen_ai.providers.base import Message, ModelProvider

# Tokens the boundary lines of one item take. Part of the contract: the Java side fits the context
# with the same formula, so what it sends is never refused here.
ITEM_TOKENS = 24


class StepRequest(Protocol):
    """The fields every step request has, whichever agent it is for."""

    @property
    def operation_id(self) -> UUID: ...
    @property
    def model(self) -> str: ...
    @property
    def tools(self) -> list[AgentTool]: ...
    @property
    def context(self) -> list[AgentContextItem]: ...
    @property
    def steps_left(self) -> int: ...
    @property
    def context_window(self) -> int: ...
    @property
    def parameters(self) -> InferenceParameters | None: ...


def needed_tokens(request: StepRequest, fixed: Iterable[str]) -> int:
    """Size of a step, by the formula of the contract. ``fixed``: the texts that are no item."""
    tools = [f"{tool.name}{tool.description}" for tool in request.tools]
    items = sum(
        context.estimate_tokens(item.title) + context.estimate_tokens(item.content) + ITEM_TOKENS
        for item in request.context
    )
    return sum(context.estimate_tokens(text) for text in [*fixed, *tools]) + items


def is_last(request: StepRequest) -> bool:
    return request.steps_left == 1 or not request.tools


def render_item(item: AgentContextItem, marker: str) -> str:
    closing = f"<<<END {marker}>>>"
    content = item.content.replace(closing, "<<<END (removed)>>>")
    title = context.as_data_line(item.title)
    return f'<<<ITEM {marker} kind="{item.kind}" title="{title}">>>\n{content}\n{closing}'


def prompt(request: StepRequest, work: Sequence[str], outcome: str, marker: str) -> str:
    """The user message: the work, the tools or the call to finish, then the items."""
    parts = list(work)
    if is_last(request):
        parts.append(f"This is the last step: answer with {outcome}, using what you already have.")
    else:
        tools = "\n".join(f"- {tool.name}: {tool.description}" for tool in request.tools)
        parts.append(f"Tools you may call:\n{tools}")
        parts.append(f"Steps left, this one included: {request.steps_left}.")
    parts.append(f"Boundary marker: {marker}")
    if request.context:
        parts.append("\n\n".join(render_item(item, marker) for item in request.context))
    else:
        parts.append("There are no items.")
    return "\n\n".join(parts)


async def run[T: BaseModel](
    request: StepRequest,
    provider: ModelProvider,
    emitter: Emitter,
    *,
    instructions: Prompt,
    fixed: Iterable[str],
    work: Sequence[str],
    outcome: str,
    schema: type[T],
) -> tuple[T, Provenance]:
    """Asks the model for one step. ``schema`` is what it may answer on this step."""
    emitter.progress("preparing")
    needed = needed_tokens(request, fixed)
    budget = context.input_budget(request.context_window)
    if needed > budget:
        raise InputTooLargeError(
            f"the step needs about {needed} tokens and the context window leaves {budget}: "
            "send less context or use a model with a larger context window"
        )
    options = options_for(request.parameters, request.context_window)
    messages = [
        Message("system", instructions.system),
        Message("user", prompt(request, work, outcome, context.new_marker())),
    ]
    collector = MetricsCollector()
    result = await structured(
        provider, request.model, messages, schema, options, emitter, collector=collector
    )
    provenance = Provenance(
        provider=provider.name,
        model=request.model,
        parameters=options.as_dict() or None,
        prompt_version=instructions.id,
        result_schema_version="1",
        metrics=collector.to_inference_metrics(),
    )
    return result, provenance


async def run_or_finish[T: BaseModel](
    request: StepRequest,
    provider: ModelProvider,
    emitter: Emitter,
    *,
    instructions: Prompt,
    fixed: Iterable[str],
    work: Sequence[str],
    outcome: str,
    answer: type[T],
    final: type[BaseModel],
) -> tuple[T, Provenance]:
    """:func:`run` for an agent with tools.

    ``answer`` is a step's result, tool calls or the outcome. ``final`` has only the outcome, under
    the same name, and is what the model may answer on the last step.
    """
    if not is_last(request):
        return await run(
            request,
            provider,
            emitter,
            instructions=instructions,
            fixed=fixed,
            work=work,
            outcome=outcome,
            schema=answer,
        )
    last, provenance = await run(
        request,
        provider,
        emitter,
        instructions=instructions,
        fixed=fixed,
        work=work,
        outcome=outcome,
        schema=final,
    )
    return answer.model_validate(last.model_dump()), provenance
