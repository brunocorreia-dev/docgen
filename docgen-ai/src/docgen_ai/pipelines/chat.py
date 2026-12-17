"""One assistant reply, without tools (EP08-T02 to EP08-T04).

The engine keeps nothing between calls: the Java application sends the whole conversation. The
newest messages and the project files that fit the context window are sent, in this order of
priority: the last user message, then earlier messages from the newest, then files in the order
the Java application chose. ``context_files`` lists the files that were actually sent.
"""

from docgen_ai.contract import ChatMessage, ChatRequest, ChatResult, Provenance
from docgen_ai.pipelines import context
from docgen_ai.pipelines.generation import MetricsCollector, complete, options_for
from docgen_ai.pipelines.runner import Emitter, OutputInvalidError
from docgen_ai.prompts import CHAT
from docgen_ai.providers.base import Message, ModelProvider


async def run(
    request: ChatRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[ChatResult, Provenance]:
    options = options_for(request.parameters, request.context_window)
    budget = context.input_budget(request.context_window)

    history: list[ChatMessage] = []
    used = 0
    for index, message in enumerate(reversed(request.messages)):
        size = context.estimate_tokens(message.content)
        if index > 0 and used + size > budget:
            break
        history.insert(0, message)
        used += size

    marker = context.new_marker()
    sent: list[context.Piece] = []
    if request.context is not None:
        for piece in context.pieces(request.context.files, budget):
            if piece.parts > 1 or used + piece.tokens() > budget:
                continue
            sent.append(piece)
            used += piece.tokens()

    system = CHAT.system
    if sent:
        system += (
            f"\n\nBoundary marker: {marker}\nProject files available to you:\n\n"
            + context.render(sent, marker)
        )
    messages = [Message("system", system)]
    messages.extend(Message(m.role, m.content) for m in history)

    emitter.progress("generating")
    collector = MetricsCollector()
    generated = await complete(
        provider,
        request.model,
        messages,
        options,
        emitter,
        stream_tokens=True,
        collector=collector,
    )
    content = generated.text.strip()
    if not content:
        raise OutputInvalidError("model returned an empty answer")
    result = ChatResult(
        message=ChatMessage(role="assistant", content=content[:100000]),
        context_files=list(dict.fromkeys(piece.path for piece in sent)),
    )
    provenance = Provenance(
        provider=provider.name,
        model=request.model,
        parameters=options.as_dict() or None,
        prompt_version=CHAT.id,
        result_schema_version="1",
        metrics=collector.to_inference_metrics(),
    )
    return result, provenance
