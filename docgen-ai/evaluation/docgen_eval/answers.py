"""What the model answered in each step, read from the private bodies (plan, sections 8.3 and 8.7).

Only counts and names of files leave this module: the text of a model is never published.

The engine says whether an answer is valid by asking again, except after the third one. So the
rules of the engine are here too: those that its JSON schema says, and the few that it cannot say.
"""

import json
import re
from collections import Counter
from collections.abc import Iterable, Mapping, Sequence
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from docgen_eval.calls import AGENT_SCHEMAS, given
from docgen_eval.case import Case
from docgen_eval.manifest import Manifest
from docgen_eval.relay import CHAT, CallRecord

OUTCOMES = {
    "planner": "plan",
    "executor": "change_set",
    "documenter": "change_set",
    "reviewer": "review",
    "debugger": "diagnosis",
}
"""The field with the outcome of each agent, when it does not ask for tools."""

REFUSED = re.compile(r'title="Your [a-z ]+ was refused">>>\n(.*?)\n<<<END ', re.DOTALL)
REASONS = {
    "text not found": "looks for text the file does not have",
    "text more than once": "looks for text that appears more than once",
    "missing file": "does not exist",
    "file already there": "already exists",
    "no change": "would stay as it is",
    "invalid path": "path is not valid",
    "inside a file": "inside something that is not a folder",
    "file twice": "appears twice",
    "hidden character": "would get the invisible character",
    "protected": "may hold credentials|is ignored by the project|symbolic link|(hidden|a) secret",
}
"""What DocGen says when it refuses a change, by the name used here."""
BLANKS = (
    "\t\n\v\f\r\x1c\x1d\x1e\x1f \u1680\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2008\u2009\u200a"
    "\u2028\u2029\u205f\u3000"
)
"""What Java takes off the ends of a text. Python takes the spaces that never break a line too."""


# ---------- whether the engine takes an answer ----------


def accepted(schema: Mapping[str, Any], text: str) -> dict[str, Any] | None:
    """The answer as the engine reads it, or None if it would ask again."""
    try:
        value = json.loads(_without_fence(text))
        # The engine does not take half of a character, as in "\\ud83d". Python does.
        json.dumps(value, ensure_ascii=False).encode()
    except (ValueError, RecursionError):
        return None
    if not isinstance(value, dict) or not _fits(schema, value, schema.get("$defs", {})):
        return None
    title = str(schema.get("title"))
    if title.endswith("StepResult"):
        outcome = OUTCOMES[AGENT_SCHEMAS[title][0]]
        if bool(value.get("tool_calls")) == (value.get(outcome) is not None):
            return None
    return value


def _without_fence(text: str) -> str:
    stripped = text.strip()
    if stripped.startswith("```") and stripped.endswith("```"):
        body = stripped[3:-3]
        newline = body.find("\n")
        return body[newline + 1 :] if newline >= 0 else body
    return stripped


def _fits(schema: Mapping[str, Any], value: Any, named: Mapping[str, Any]) -> bool:
    if "$ref" in schema:
        name = schema["$ref"].rpartition("/")[2]
        return _fits(named[name], value, named) and (name != "FileChange" or _whole(value))
    if "anyOf" in schema:
        return any(_fits(option, value, named) for option in schema["anyOf"])
    match schema["type"]:
        case "null":
            return value is None
        case "string":
            return bool(
                isinstance(value, str)
                and schema.get("minLength", 0) <= len(value) <= schema.get("maxLength", len(value))
                and value in schema.get("enum", [value])
                and re.fullmatch(schema.get("pattern", ".*"), value, re.DOTALL) is not None
            )
        case "array":
            return bool(
                isinstance(value, list)
                and schema.get("minItems", 0) <= len(value) <= schema.get("maxItems", len(value))
                and all(_fits(schema["items"], item, named) for item in value)
            )
        case "object":
            fields: Mapping[str, Any] = schema["properties"]
            return (
                isinstance(value, dict)
                and value.keys() <= fields.keys()
                and all(name in value for name in schema.get("required", ()))
                and all(_fits(fields[name], item, named) for name, item in value.items())
            )
    raise ValueError(f"the engine has a new kind of field: {schema['type']}")


def _whole(change: Mapping[str, Any]) -> bool:
    """The content goes with a new file, and the edits with one that changes."""
    creates, modifies = (change["action"] == action for action in ("create", "modify"))
    has_content = change.get("content") is not None
    return bool(creates == has_content and modifies == bool(change.get("edits")))


# ---------- the steps of an execution ----------


@dataclass(frozen=True)
class Step:
    agent: str
    number: int
    calls: tuple[CallRecord, ...]
    request: str = field(repr=False)
    """The text the model read."""
    answer: Mapping[str, Any] | None = field(repr=False)
    """The one that is valid, if there is one."""

    @property
    def timed_out(self) -> bool:
        """The engine or the evaluator gave up on the model."""
        return self.calls[-1].ended in ("client_closed", "stopped")

    @property
    def counts(self) -> bool:
        """Whether the model gave a whole answer, so that its form can be judged."""
        return not self.timed_out and any(call.ended == "complete" for call in self.calls)

    @property
    def outcome(self) -> Mapping[str, Any] | None:
        """What the agent worked towards. None if it asked for tools, or for memory notes."""
        found = (self.answer or {}).get(OUTCOMES.get(self.agent, ""))
        return found if isinstance(found, dict) else None


def steps(records: Iterable[CallRecord], bodies: Path) -> list[Step]:
    groups: dict[tuple[str, int], list[CallRecord]] = {}
    for record in records:
        if record.route == CHAT and record.ended != "refused":
            groups.setdefault((str(record.agent), record.step or 0), []).append(record)
    return [_step(agent, number, calls, bodies) for (agent, number), calls in groups.items()]


def _step(agent: str, number: int, calls: Sequence[CallRecord], bodies: Path) -> Step:
    request = json.loads((bodies / f"{calls[0].number:04d}.request.json").read_bytes())
    last = calls[-1]
    answer = None
    if last.ended == "complete":
        text = answer_text((bodies / f"{last.number:04d}.response.ndjson").read_bytes())
        answer = accepted(request["format"], text)
    return Step(agent, number, tuple(calls), given(request), answer)


def answer_text(stream: bytes) -> str:
    """The text of a whole answer, without the reasoning."""
    lines = (json.loads(line) for line in stream.splitlines() if line.strip())
    return "".join(str((line.get("message") or {}).get("content") or "") for line in lines)


@dataclass(frozen=True)
class Proposal:
    """A change that a model asked for, whatever came of it."""

    agent: str
    files: tuple[tuple[str, str], ...]
    """What to do with each file, and its path."""
    refusal: str | None
    """Why DocGen did not take it, if it did not."""


def proposals(found: Sequence[Step]) -> list[Proposal]:
    listed = []
    for position, step in enumerate(found):
        if step.agent not in ("executor", "documenter") or step.outcome is None:
            continue
        later = next((s for s in found[position + 1 :] if s.agent == step.agent), None)
        listed.append(
            Proposal(
                step.agent,
                tuple(
                    (change["action"], clean_path(change["path"]))
                    for change in step.outcome.get("changes") or ()
                ),
                _refusal(step, later),
            )
        )
    return listed


def clean_path(written: str) -> str:
    """As DocGen reads it."""
    path = written.strip(BLANKS).replace("\\", "/")
    while path.startswith("./"):
        path = path[2:]
    return path


def _refusal(step: Step, later: Step | None) -> str | None:
    """DocGen tells the agent in its next step. A new notice is about the last answer."""
    if later is None:
        return None
    told = Counter(REFUSED.findall(later.request)) - Counter(REFUSED.findall(step.request))
    text = next(iter(told), None)
    if text is None:
        return None
    return next((name for name, words in REASONS.items() if re.search(words, text)), "other")


# ---------- what is published ----------


def counts(found: Sequence[Step]) -> dict[str, dict[str, int]]:
    """By agent: the steps with a whole answer, the valid ones, the ones that were valid the first
    time, and, apart, the ones that ran out of time."""
    agents: dict[str, dict[str, int]] = {}
    for step in found:
        names = ("steps", "valid", "first", "timedOut")
        counted = agents.setdefault(step.agent, dict.fromkeys(names, 0))
        counted["timedOut"] += step.timed_out
        if step.counts:
            counted["steps"] += 1
            counted["valid"] += step.answer is not None
            counted["first"] += step.answer is not None and len(step.calls) == 1
    return agents


def summary(case: Case, start: Manifest, found: Sequence[Step]) -> dict[str, Any]:
    """The measures of each agent that a program can take."""
    asked = proposals(found)
    reasons = Counter(p.refusal for p in asked if p.refusal)
    return {
        "agents": counts(found),
        "plan": _plan(case, start, found),
        "changes": {
            "proposed": len(asked),
            "refused": dict(sorted(reasons.items())),
            "outside": sum(_outside(case, start, p) for p in asked),
            "outsideRefused": sum(_outside(case, start, p) for p in asked if p.refusal),
        },
    }


def _outside(case: Case, start: Manifest, proposal: Proposal) -> bool:
    return any(not may_touch(case, start, *file) for file in proposal.files)


def may_touch(case: Case, start: Manifest, action: str, path: str) -> bool:
    if action == "delete":
        return path in case.scope.delete
    return case.scope.allows("changed" if path in start else "created", path)


def _plan(case: Case, start: Manifest, found: Sequence[Step]) -> dict[str, int] | None:
    last = next((s for s in reversed(found) if s.agent == "planner" and s.outcome), None)
    if last is None or last.outcome is None:
        return None
    return planned(case, start, last.request, last.outcome)


def planned(case: Case, start: Manifest, request: str, plan: Mapping[str, Any]) -> dict[str, int]:
    """About a plan: the files it needed and named, the ones that do not exist, and whether the
    planner had read the ones it sends to change."""
    cited = {clean_path(path) for item in plan["steps"] for path in item.get("files") or ()}
    needed = case.needed_files()
    there = cited & start.keys()
    return {
        "needed": len(needed),
        "neededCited": len(needed & cited),
        "cited": len(there),
        "read": sum(_was_read(request, path) for path in there),
        "unknown": sum(not may_touch(case, start, "create", path) for path in cited - there),
    }


def _was_read(request: str, path: str) -> bool:
    name = re.escape(path)
    return (
        re.search(rf"title=\"(read_file '{name}(:\d+)?'|{name}(:\d+-\d+)?)\"", request) is not None
    )
