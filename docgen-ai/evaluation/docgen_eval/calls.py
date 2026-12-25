"""Reads a request on its way to the model: which agent made it, which attempt it is, its hash.

The relay sees one HTTP body at a time and nothing else, so everything it knows about a call comes
from here. The reading is strict on purpose. The code under evaluation runs in the same zone as
DocGen and can reach the relay, so a body that the engine would not send is refused (plan, 10.1).
"""

import hashlib
import json
import re
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from typing import Any

# The title of the JSON schema of the answer says who is asking, and whether it is the agent's
# last step, when the model may only answer with the outcome.
AGENT_SCHEMAS: Mapping[str, tuple[str, bool]] = {
    "PlannerStepResult": ("planner", False),
    "FinalPlan": ("planner", True),
    "ExecutorStepResult": ("executor", False),
    "FinalChangeSet": ("executor", True),
    "ReviewerStepResult": ("reviewer", False),
    "FinalReview": ("reviewer", True),
    "DebuggerStepResult": ("debugger", False),
    "FinalDiagnosis": ("debugger", True),
    "DocumenterStepResult": ("documenter", False),
    "FinalDocumentation": ("documenter", True),
    "MemoryNotesResult": ("memory", True),
}
REQUEST_FIELDS = frozenset({"model", "messages", "stream", "options", "format"})
OPTIONS = frozenset({"num_ctx", "num_predict", "temperature", "seed"})
MAX_ATTEMPTS = 3
# Stands for the random marker of every request, when requests are compared and in the controlled
# baseline. It has the form of a real one, and no case may contain it.
FIXED_MARKER = "5e7ab1e5e7ab"
_MARKER = re.compile(
    r"^Boundary marker: ([0-9a-f]{12})\n\n(?=<<<ITEM \1 |There are no items\.\Z)", re.MULTILINE
)


class NotAnEngineCallError(ValueError):
    """The body is not one the engine sends. The message is fixed text, never part of the body."""


@dataclass(frozen=True)
class EngineCall:
    """One request of an agent to the model."""

    agent: str
    last_step: bool
    attempt: int
    model: str
    prompt: str
    """Identifier of the system prompt, such as ``planner-step-v1``."""
    prompt_sha256: str
    schema: str
    schema_sha256: str
    marker: str
    options: Mapping[str, int | float]
    sha256: str
    """Of the request without what changes on its own: the marker and the name of the model."""


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def encode(value: Any) -> bytes:
    """JSON the way the engine's HTTP client writes it. The order of the fields is kept: the order
    of the properties of a schema changes what the model is made to write."""
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False).encode()


def decode(body: bytes) -> Any:
    """Like ``json.loads``, but refuses what two parsers could read differently."""

    def unique(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
        found = dict(pairs)
        if len(found) != len(pairs):
            raise ValueError("repeated field")
        return found

    def refuse(_: str) -> Any:
        raise ValueError("not a JSON number")

    return json.loads(body, object_pairs_hook=unique, parse_constant=refuse)


def read_call(body: bytes, prompts: Mapping[str, str]) -> EngineCall:
    """``prompts``: the system prompts of the product under evaluation, hash to identifier."""
    try:
        request = decode(body)
    except (ValueError, RecursionError):
        raise NotAnEngineCallError("the body is not JSON") from None
    if not isinstance(request, dict) or set(request) != REQUEST_FIELDS:
        raise NotAnEngineCallError("the fields are not those of the engine")
    if request["stream"] is not True:
        raise NotAnEngineCallError("the engine always streams")
    model = request["model"]
    if not isinstance(model, str) or not model:
        raise NotAnEngineCallError("no model")
    schema = request["format"]
    title = schema.get("title") if isinstance(schema, dict) else None
    if not isinstance(title, str) or title not in AGENT_SCHEMAS:
        raise NotAnEngineCallError("the schema is not of an agent")
    agent, last_step = AGENT_SCHEMAS[title]
    system, user, attempt = _conversation(request["messages"])
    prompt_sha256 = sha256(system.encode())
    prompt = prompts.get(prompt_sha256)
    if prompt is None or prompt.split("-")[0] != agent:
        raise NotAnEngineCallError("the system prompt is not the agent's")
    markers = _MARKER.findall(user)
    if len(markers) != 1:
        raise NotAnEngineCallError("no single boundary marker")
    return EngineCall(
        agent=agent,
        last_step=last_step,
        attempt=attempt,
        model=model,
        prompt=prompt,
        prompt_sha256=prompt_sha256,
        schema=title,
        schema_sha256=sha256(encode(schema)),
        marker=markers[0],
        options=_options(request["options"]),
        sha256=_comparable_hash(request, markers[0]),
    )


def given(request: Mapping[str, Any]) -> str:
    """What the agent was given to work with, the same in every attempt of a step."""
    return str(request["messages"][1]["content"])


def _conversation(messages: Any) -> tuple[str, str, int]:
    """The system prompt, the first message of the engine and the number of the attempt.

    An invalid answer goes back to the model with a correction, so each extra attempt adds one
    message of the assistant and one of the user.
    """
    if not isinstance(messages, list) or not all(
        isinstance(m, dict)
        and set(m) == {"role", "content"}
        and isinstance(m["role"], str)
        and isinstance(m["content"], str)
        for m in messages
    ):
        raise NotAnEngineCallError("the messages are not those of the engine")
    roles = [m["role"] for m in messages]
    retries = roles.count("assistant")
    attempt = retries + 1
    if attempt > MAX_ATTEMPTS or roles != ["system", "user", *["assistant", "user"] * retries]:
        raise NotAnEngineCallError("the messages are not in the order of the engine")
    return messages[0]["content"], messages[1]["content"], attempt


def _options(options: Any) -> dict[str, int | float]:
    if (
        not isinstance(options, dict)
        or not set(options) <= OPTIONS
        or not all(
            isinstance(value, int | float) and not isinstance(value, bool)
            for value in options.values()
        )
    ):
        raise NotAnEngineCallError("the options are not those of the engine")
    return dict(options)


def _comparable_hash(request: Mapping[str, Any], marker: str) -> str:
    comparable = encode({**request, "model": "model"})
    return sha256(comparable.replace(marker.encode(), FIXED_MARKER.encode()))


def execution_seed(evaluation: str, case: str, repetition: int) -> int:
    """The same for every configuration, so that two of them can be compared by case."""
    return _seed(evaluation, case, repetition)


def call_seed(execution: int, agent: str, step: int, attempt: int) -> int:
    """``step`` counts the steps of this agent only: one more search of the planner does not move
    the seeds of the executor."""
    return _seed(execution, agent, step, attempt)


def _seed(*parts: str | int) -> int:
    digest = hashlib.sha256("\0".join(str(part) for part in parts).encode()).digest()
    return int.from_bytes(digest[:4]) & 0x7FFF_FFFF


@dataclass(frozen=True)
class Change:
    """What the controlled baseline changed in a request, before and after."""

    field: str
    before: Any
    after: Any


def controlled(
    body: bytes, call: EngineCall, seed: int, *, disable_thinking: bool
) -> tuple[bytes, list[Change]]:
    """The request with temperature 0, a known seed, the fixed marker and, when the model lets it,
    no reasoning (plan, 7.2). Nothing else may change, and that is checked on the result."""
    before = decode(body)
    after = json.loads(encode(before).replace(call.marker.encode(), FIXED_MARKER.encode()))
    changes = [Change("marker", call.marker, FIXED_MARKER)]
    for name, value in (("temperature", 0), ("seed", seed)):
        changes.append(Change(f"options.{name}", call.options.get(name), value))
        after["options"][name] = value
    if disable_thinking:
        changes.append(Change("think", None, False))
        after["think"] = False
    unexpected = differences(before, after, call.marker) - {change.field for change in changes}
    if unexpected:
        raise RuntimeError(f"the controlled request changed more than it may: {sorted(unexpected)}")
    return encode(after), changes


def differences(before: Any, after: Any, marker: str, path: str = "") -> set[str]:
    """The fields that are not the same in both, with the exchange of the marker as one field."""
    if isinstance(before, dict) and isinstance(after, dict):
        found: set[str] = set()
        for key in before.keys() | after.keys():
            where = f"{path}.{key}" if path else str(key)
            if key not in before or key not in after:
                found.add(where)
            else:
                found |= differences(before[key], after[key], marker, where)
        return found
    if _is_list(before) and _is_list(after) and len(before) == len(after):
        return {
            field
            for index, (old, new) in enumerate(zip(before, after, strict=True))
            for field in differences(old, new, marker, f"{path}[{index}]")
        }
    if before == after and type(before) is type(after):
        return set()
    if isinstance(before, str) and before.replace(marker, FIXED_MARKER) == after:
        return {"marker"}
    return {path}


def _is_list(value: Any) -> bool:
    return isinstance(value, Sequence) and not isinstance(value, str)
