"""One assistant reply, without tools (EP08-T02 to EP08-T04).

The engine keeps nothing between calls: the Java application sends the whole conversation. The
newest messages and the project files that fit the context window are sent, in this order of
priority: the last user message, then earlier messages from the newest, then files in the order
the Java application chose. ``context_files`` lists the files that were actually sent, whole or
in part (a large file is cut into parts at line ends; its leading parts are sent while they fit).

Repository files are untrusted: they never go into the system message. They are sent as a user
message of their own, between boundaries with a random marker, followed by a fixed assistant
acknowledgement so that the roles keep alternating before the real conversation starts.
"""

from docgen_ai.contract import ChatMessage, ChatRequest, ChatResult, Provenance
from docgen_ai.pipelines import context
from docgen_ai.pipelines.generation import MetricsCollector, complete, options_for
from docgen_ai.pipelines.runner import Emitter, OutputInvalidError
from docgen_ai.prompts import CHAT, CHAT_FILES, CHAT_FILES_ACK
from docgen_ai.providers.base import Message, ModelProvider

MAX_ANSWER_CHARS = 100000
# A large file is cut into parts of at most this share of the budget, so that one file cannot
# take the whole window while its first parts can still be sent.
PART_SHARE = 4
FRAMING_TOKENS = context.estimate_tokens(CHAT_FILES + CHAT_FILES_ACK) + 8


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
    # The kept conversation starts with a user message, like the one the Java application sends.
    while history[0].role != "user":
        history.pop(0)

    marker = context.new_marker()
    sent = select_files(request, budget - used - FRAMING_TOKENS)

    messages = [Message("system", CHAT.system)]
    if sent:
        messages.append(
            Message("user", CHAT_FILES.format(marker=marker, files=context.render(sent, marker)))
        )
        messages.append(Message("assistant", CHAT_FILES_ACK))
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
        max_chars=MAX_ANSWER_CHARS,
        collector=collector,
    )
    content = generated.text.strip()
    if not content:
        raise OutputInvalidError("model returned an empty answer")
    result = ChatResult(
        message=ChatMessage(role="assistant", content=content[:MAX_ANSWER_CHARS]),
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


def select_files(request: ChatRequest, room: int) -> list[context.Piece]:
    """Files in the order given while they fit ``room`` tokens; of a large file, its leading parts.

    A part is only sent after the part before it, so the model never sees a file's middle without
    its beginning.
    """
    if request.context is None or room <= 0:
        return []
    sent: list[context.Piece] = []
    used = 0
    skipped: set[str] = set()
    part_budget = max(context.input_budget(request.context_window) // PART_SHARE, 256)
    for piece in context.pieces(request.context.files, part_budget):
        if piece.path in skipped:
            continue
        if used + piece.tokens() > room:
            skipped.add(piece.path)
            continue
        sent.append(piece)
        used += piece.tokens()
    return sent
