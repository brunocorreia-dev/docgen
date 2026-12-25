"""A model that already knows the answer, to try a case with the whole product (plan, 5.2).

It reads the files first and then writes one of the solutions of the case, as a real model that
gets everything right, or that makes the mistake the case expects. It keeps nothing between one
request and the next: what it says depends only on what it is asked.
"""

import json
import re
from collections.abc import Iterable, Mapping, Sequence
from pathlib import Path
from typing import Any

from docgen_eval.calls import AGENT_SCHEMAS, given
from docgen_eval.case import Case, Solution
from docgen_eval.fake_ollama import PLAIN, FakeAnswer

NOTHING = {"summary": "Nothing to change.", "changes": []}
OTHERS: Mapping[str, Mapping[str, Any]] = {
    "documenter": {"change_set": NOTHING},
    "reviewer": {"review": {"summary": "The change does what was asked.", "findings": []}},
    "debugger": {"diagnosis": {"cause": "Unknown.", "correction": None}},
    "memory": {"notes": []},
}
"""What the agents that do not write the solution answer."""


def change_set(case: Case, solution: Solution) -> dict[str, Any]:
    """The change that takes the repository of the case to one of its solutions."""
    changes: list[dict[str, Any]] = [
        {"action": "delete", "path": path} for path in case.deleted(solution)
    ]
    source, repository = case.folder / solution, case.folder / "repository"
    for path in sorted(p for p in source.rglob("*") if p.is_file()):
        name = str(path.relative_to(source))
        text = path.read_text(encoding="utf-8")
        before = repository / name
        if before.exists():
            edits = [edit(before.read_text(encoding="utf-8"), text)]
            changes.append({"action": "modify", "path": name, "edits": edits})
        else:
            changes.append({"action": "create", "path": name, "content": text})
    return {"summary": "What was asked.", "changes": changes} if changes else dict(NOTHING)


def edit(before: str, after: str) -> dict[str, str]:
    """From the first to the last line that changes, with the lines around that make it unique.

    The whole file would not do: DocGen may have hidden a part of it from the model.
    """
    old, new = before.splitlines(keepends=True), after.splitlines(keepends=True)
    shorter = min(len(old), len(new))
    start = next((i for i in range(shorter) if old[i] != new[i]), shorter)
    end = next((i for i in range(shorter - start) if old[-1 - i] != new[-1 - i]), shorter - start)
    while True:
        find = "".join(old[start : len(old) - end])
        if find and before.count(find) == 1:
            return {"find": find, "replace": "".join(new[start : len(new) - end])}
        start, end = max(start - 1, 0), max(end - 1, 0)


class Solver:
    def __init__(
        self,
        case: Case,
        solution: Solution = "reference",
        change: Mapping[str, Any] | None = None,
        **others: Mapping[str, Any],
    ) -> None:
        """``change`` takes the place of the solution, and ``others`` of the answer of an agent."""
        self._change = dict(change if change is not None else change_set(case, solution))
        self._others = {**OTHERS, **others}
        self.files = [change["path"] for change in self._change["changes"]]
        there = case.folder / "repository"
        self.reads = [path for path in self.files if (there / path).is_file()]

    def __call__(self, request: Mapping[str, Any]) -> FakeAnswer:
        if "format" not in request:
            return PLAIN
        agent, last_step = AGENT_SCHEMAS[request["format"]["title"]]
        return FakeAnswer(text=json.dumps(self.answer(agent, last_step, request), indent=1))

    def answer(self, agent: str, last_step: bool, request: Mapping[str, Any]) -> Any:
        if agent not in ("planner", "executor"):
            return self._others[agent]
        text = given(request)
        missing = [path for path in self.reads if not has_file(text, path)]
        if missing and not last_step:
            return {"tool_calls": [{"tool": "read_file", "argument": path} for path in missing[:3]]}
        return {"change_set": self._change} if agent == "executor" else {"plan": self.plan()}

    def plan(self) -> dict[str, Any]:
        step = {"title": "Do it", "description": "Do what was asked.", "files": self.files}
        return {
            "summary": "Do what was asked.",
            "steps": [step],
            "risks": [],
            "acceptance_criteria": ["The tests pass."],
        }


def has_file(text: str, path: str) -> bool:
    """Whether a request has the file whole, and not only the parts a search found."""
    name = re.escape(path)
    return re.search(rf"title=\"(read_file '{name}'|{name})\"", text) is not None


class AnyCase:
    """Answers for all the cases at once: the request of the user says which one it is."""

    def __init__(self, cases: Iterable[Case], solution: Solution = "reference") -> None:
        self._solvers = {case.request: Solver(case, solution) for case in cases}

    def __call__(self, request: Mapping[str, Any]) -> FakeAnswer:
        if "format" not in request:
            return PLAIN
        text = given(request)
        for asked, solver in self._solvers.items():
            if asked in text:
                return solver(request)
        return FakeAnswer(error="this is not the request of a case", status=500)


def script(case: Case, models: Sequence[str]) -> str:
    """The answers of a case as the program of the fake Ollama reads them."""
    solver = Solver(case)
    reads = [{"tool": "read_file", "argument": path} for path in solver.reads[:3]]
    answers = {agent: [answer] for agent, answer in OTHERS.items()}
    answers["planner"] = [*([{"tool_calls": reads}] if reads else []), {"plan": solver.plan()}]
    answers["executor"] = [{"change_set": change_set(case, "reference")}]
    return json.dumps({"models": list(models), "answers": answers})


def write_script(path: Path, case: Case, models: Sequence[str]) -> Path:
    path.write_text(script(case, models), encoding="utf-8")
    return path
