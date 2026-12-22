"""Provider that calls no model.

``stream`` is the echo pipeline's source: the prompt itself, split into tokens.

``FakeProvider`` is programmable: tests queue replies (text, an exception, or a callable that
looks at the request) and set a delay per token. Without a script it answers with
``default_reply``: valid JSON for the structured outputs of the pipelines and an echo of the last
user message otherwise, so that the Java end-to-end tests can drive every pipeline without a model.
"""

import asyncio
import contextlib
import json
import re
from collections import deque
from collections.abc import AsyncIterator, Callable, Mapping, Sequence
from dataclasses import dataclass, field
from typing import Any

from docgen_ai.contract import ModelDetails, ModelInfo, ProviderStatus
from docgen_ai.providers.base import (
    ChatChunk,
    ChatOptions,
    Completion,
    Message,
    ModelNotFoundError,
    PullProgress,
)

NAME = "fake"
DEFAULT_MODEL = "fake-model"
_TOKEN = re.compile(r"\S+\s*|\s+")


def split_tokens(text: str) -> list[str]:
    """Words with their trailing whitespace; joining the tokens gives back the text."""
    return _TOKEN.findall(text)


async def stream(text: str, delay_ms: int, cancelled: asyncio.Event) -> AsyncIterator[str]:
    """Yields the tokens of ``text``, waiting ``delay_ms`` before each; stops once cancelled."""
    for token in split_tokens(text):
        if delay_ms:
            with contextlib.suppress(TimeoutError):
                await asyncio.wait_for(cancelled.wait(), delay_ms / 1000)
        if cancelled.is_set():
            return
        yield token


@dataclass(frozen=True)
class ChatCall:
    """What a pipeline asked the fake provider, for assertions in tests."""

    model: str
    messages: tuple[Message, ...]
    options: ChatOptions
    json_schema: Mapping[str, Any] | None


Reply = str | BaseException | Callable[[ChatCall], str]


def default_reply(call: ChatCall) -> str:
    """Schema-valid JSON for the pipelines' structured outputs; otherwise echoes the user."""
    title = (call.json_schema or {}).get("title")
    if title == "AnalysisNarrative":
        return json.dumps(
            {
                "summary": "Summary written by the fake provider.",
                "architecture": "Architecture described by the fake provider.",
                "components": [
                    {"name": "Fake component", "description": "Produced without a model."}
                ],
                "observations": ["No model was called."],
            }
        )
    if title == "ChunkSummary":
        return json.dumps({"summary": "Part summarized by the fake provider.", "components": []})
    if title == "DocumentDraft":
        return json.dumps(
            {
                "title": "Fake document",
                "sections": [{"heading": "Overview", "content": "Written by the fake provider."}],
            }
        )
    if title == "RequirementsReviewResult":
        return json.dumps(
            {
                "summary": "Review written by the fake provider.",
                "findings": [
                    {
                        "kind": "gap",
                        "requirements": ["REQ-001"],
                        "description": "Nothing says how a forgotten password is recovered.",
                        "suggested_requirement": {
                            "title": "Password recovery",
                            "description": "Users can reset a forgotten password by e-mail.",
                            "category": "functional",
                            "priority": "should",
                        },
                    }
                ],
            }
        )
    if title == "PlannerStepResult" and not _saw_tool_result(call):
        # One look at the project first, so that end-to-end tests go through the tool loop.
        return json.dumps({"tool_calls": [{"tool": "list_files", "argument": ""}]})
    if title in ("PlannerStepResult", "FinalPlan"):
        return json.dumps(
            {
                "plan": {
                    "summary": "Plan written by the fake provider.",
                    "steps": [
                        {
                            "title": "Change the README",
                            "description": "Describe the change in the README.",
                            "files": ["README.md"],
                        }
                    ],
                    "risks": ["No model was called."],
                    "acceptance_criteria": ["The README describes the change."],
                }
            }
        )
    if title in ("ExecutorStepResult", "FinalChangeSet"):
        return json.dumps(_executor_reply(call))
    if title in _AGENT_REPLIES:
        return json.dumps(_AGENT_REPLIES[title])
    users = [m.content for m in call.messages if m.role == "user"]
    return f"Fake reply to: {users[-1][:200]}" if users else "Fake reply."


_REVIEW = {
    "review": {
        "summary": "Review written by the fake provider.",
        "findings": [
            {
                "category": "quality",
                "severity": "low",
                "path": "README.md",
                "message": "No model looked at this change.",
                "suggestion": "Review it with a real model.",
            }
        ],
    }
}
_DIAGNOSIS = {
    "diagnosis": {
        "cause": "Cause guessed by the fake provider.",
        "correction": {
            "title": "Change the README again",
            "description": "Add the line the verification looks for.",
            "files": ["README.md"],
        },
    }
}
_DOCUMENTATION = {"change_set": {"summary": "The fake provider documents nothing.", "changes": []}}
# The agents that work after the last step of a plan, which answer without using a tool.
_AGENT_REPLIES: dict[str, Any] = {
    "ReviewerStepResult": _REVIEW,
    "FinalReview": _REVIEW,
    "DebuggerStepResult": _DIAGNOSIS,
    "FinalDiagnosis": _DIAGNOSIS,
    "DocumenterStepResult": _DOCUMENTATION,
    "FinalDocumentation": _DOCUMENTATION,
    "MemoryNotesResult": {
        "notes": [
            {
                "category": "decision",
                "title": "The README describes each change",
                "body": "Decided by the fake provider, to have something to remember.",
            }
        ]
    },
}

_README_READ = re.compile(
    r"^<<<ITEM [0-9a-f]{12} kind=\"(tool_result|notice)\" title=\"read_file 'README\.md'\">>>\n"
    r"([^\n]*)\n([^\n]*)",
    re.MULTILINE,
)


def _executor_reply(call: ChatCall) -> dict[str, Any]:
    """Reads README.md, then adds a line under its first one, or creates it when there is none.

    The edit is made from what the tool answered, so an end-to-end test goes through the same
    path as a real model: the tool loop, an edit found in the file, a diff.
    """
    seen = [
        found
        for m in call.messages
        if m.role == "user"
        for found in _README_READ.finditer(m.content)
    ]
    if not seen and (call.json_schema or {}).get("title") == "ExecutorStepResult":
        return {"tool_calls": [{"tool": "read_file", "argument": "README.md"}]}
    first_line = seen[-1].group(3) if seen and seen[-1].group(1) == "tool_result" else ""
    added = "Changed by the fake provider."
    if first_line.strip():
        edit = {"find": first_line, "replace": f"{first_line}\n\n{added}"}
        change: dict[str, Any] = {"action": "modify", "path": "README.md", "edits": [edit]}
    else:
        change = {"action": "create", "path": "README.md", "content": f"# Fake\n\n{added}\n"}
    return {"change_set": {"summary": "Changes by the fake provider.", "changes": [change]}}


def _saw_tool_result(call: ChatCall) -> bool:
    return any(' kind="tool_result" ' in m.content for m in call.messages if m.role == "user")


@dataclass
class FakeProvider:
    models: list[ModelInfo] = field(
        default_factory=lambda: [ModelInfo(name=DEFAULT_MODEL, size_bytes=1)]
    )
    available: bool = True
    token_delay_ms: int = 0
    pull_steps: int = 3
    fallback: Callable[[ChatCall], str] = default_reply
    calls: list[ChatCall] = field(default_factory=list)
    _replies: deque[Reply] = field(default_factory=deque)

    @property
    def name(self) -> str:
        return NAME

    def queue(self, *replies: Reply) -> None:
        """Replies consumed in order by the next ``chat`` calls, before ``fallback``."""
        self._replies.extend(replies)

    async def aclose(self) -> None:
        return None

    async def status(self) -> ProviderStatus:
        if not self.available:
            return ProviderStatus(status="unavailable", detail="fake provider switched off")
        return ProviderStatus(status="available", version="fake")

    async def list_models(self) -> list[ModelInfo]:
        return list(self.models)

    def _require(self, name: str) -> ModelInfo:
        for model in self.models:
            if model.name == name:
                return model
        raise ModelNotFoundError(f"model '{name}' not found")

    async def model_details(self, name: str) -> ModelDetails:
        model = self._require(name)
        return ModelDetails(name=model.name, family="fake", context_length=8192)

    async def delete_model(self, name: str) -> None:
        self.models.remove(self._require(name))

    async def pull_model(self, name: str) -> AsyncIterator[PullProgress]:
        yield PullProgress(status="pulling manifest")
        total = 1000
        for step in range(1, self.pull_steps + 1):
            await self._pause()
            yield PullProgress(
                status="downloading", total=total, completed=total * step // self.pull_steps
            )
        if all(model.name != name for model in self.models):
            self.models.append(ModelInfo(name=name, size_bytes=total))
        yield PullProgress(status="success")

    async def chat(
        self,
        model: str,
        messages: Sequence[Message],
        options: ChatOptions,
        json_schema: Mapping[str, Any] | None = None,
    ) -> AsyncIterator[ChatChunk]:
        self._require(model)
        call = ChatCall(model, tuple(messages), options, json_schema)
        self.calls.append(call)
        reply = self._replies.popleft() if self._replies else self.fallback
        if isinstance(reply, BaseException):
            raise reply
        text = reply if isinstance(reply, str) else reply(call)
        tokens = split_tokens(text)
        for token in tokens:
            await self._pause()
            yield ChatChunk(text=token)
        yield ChatChunk(
            text="",
            completion=Completion(
                total_duration_ms=float(len(tokens)),
                load_duration_ms=0.0,
                prompt_tokens=sum(len(m.content) for m in messages) // 4,
                completion_tokens=len(tokens),
                generation_duration_ms=float(max(len(tokens), 1)),
            ),
        )

    async def _pause(self) -> None:
        if self.token_delay_ms:
            await asyncio.sleep(self.token_delay_ms / 1000)
        else:
            await asyncio.sleep(0)
