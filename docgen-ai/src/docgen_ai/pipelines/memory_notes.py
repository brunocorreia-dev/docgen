"""The memory agent's notes (contract 1.7, D-38, D-49): what a finished task leaves worth keeping.

One call and no tools: finding what the memory already has is a search the Java application makes.
What is returned is a proposal, which nobody finds in the memory before the developer approves it.
"""

from dataclasses import dataclass, field
from uuid import UUID

from docgen_ai.contract import (
    AgentContextItem,
    AgentTool,
    InferenceParameters,
    MemoryNotesRequest,
    MemoryNotesResult,
    Provenance,
)
from docgen_ai.pipelines import agent_step, context
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import MEMORY
from docgen_ai.providers.base import ModelProvider

OUTCOME = "the notes"


@dataclass(frozen=True)
class _OnlyStep:
    """The request as the only step of an agent without tools."""

    operation_id: UUID
    model: str
    context: list[AgentContextItem]
    context_window: int
    parameters: InferenceParameters | None
    tools: list[AgentTool] = field(default_factory=list)
    steps_left: int = 1


async def run(
    request: MemoryNotesRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[MemoryNotesResult, Provenance]:
    project = context.as_data_line(request.project_name)
    return await agent_step.run(
        _OnlyStep(
            request.operation_id,
            request.model,
            request.context,
            request.context_window,
            request.parameters,
        ),
        provider,
        emitter,
        instructions=MEMORY,
        fixed=[request.request],
        work=[
            f'Project: "{project}"',
            f"The developer's request, now done:\n{request.request}",
        ],
        outcome=OUTCOME,
        schema=MemoryNotesResult,
    )
