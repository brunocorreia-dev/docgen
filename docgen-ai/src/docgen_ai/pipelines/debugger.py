"""One step of the debugger agent (contract 1.7, D-49): tool calls, or a diagnosis.

It runs nothing and changes nothing. The correction it proposes is a step the developer accepts or
not; the executor carries it out, and the same verifications tell whether it worked.
"""

from pydantic import BaseModel, ConfigDict

from docgen_ai.contract import AgentStepRequest, DebuggerStepResult, Diagnosis, Provenance
from docgen_ai.pipelines import agent_step, context
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.prompts import DEBUGGER
from docgen_ai.providers.base import ModelProvider

OUTCOME = "the diagnosis"


class FinalDiagnosis(BaseModel):
    """What the model may answer on the last step."""

    model_config = ConfigDict(extra="forbid", frozen=True)

    diagnosis: Diagnosis


def fixed_texts(request: AgentStepRequest) -> list[str]:
    return [request.request]


def work(request: AgentStepRequest) -> list[str]:
    project = context.as_data_line(request.project_name)
    return [
        f'Project: "{project}"',
        f"The developer's request:\n{request.request}",
        "The changes made to answer it did not pass the project's verifications. Find out why. "
        'The verifications that failed are the items of kind "check".',
    ]


async def run(
    request: AgentStepRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[DebuggerStepResult, Provenance]:
    return await agent_step.run_or_finish(
        request,
        provider,
        emitter,
        instructions=DEBUGGER,
        fixed=fixed_texts(request),
        work=work(request),
        outcome=OUTCOME,
        answer=DebuggerStepResult,
        final=FinalDiagnosis,
    )
