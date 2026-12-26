"""A model that already knows the answer, to try a case with the whole product (plan, 5.2).

It reads the files first and then writes one of the solutions of the case, as a real model that
gets everything right, or that makes the mistake the case expects. It keeps nothing between one
request and the next: what it says depends only on what it is asked.
"""

import json
import re
import shutil
from collections.abc import Iterable, Mapping, Sequence
from pathlib import Path
from typing import Any

from docgen_eval.answers import OUTCOMES
from docgen_eval.calls import AGENT_SCHEMAS, given, sha256
from docgen_eval.case import CASES, Case, Solution, copy_into, load_all
from docgen_eval.fake_ollama import PLAIN, FakeAnswer, FakeModel, serve
from docgen_eval.httpd import LOOPBACK
from docgen_eval.inference import Server
from docgen_eval.provider import ENVIRONMENT
from docgen_eval.steps import StepCase, load_steps
from docgen_eval.zone import PROGRAMS, Bind

NOTHING = {"summary": "Nothing to change.", "changes": []}
OTHERS: Mapping[str, Mapping[str, Any]] = {
    "documenter": {"change_set": NOTHING},
    "reviewer": {"review": {"summary": "The change does what was asked.", "findings": []}},
    "debugger": {"diagnosis": {"cause": "Unknown.", "correction": None}},
    "memory": {"notes": []},
}
"""What the agents that do not write the solution answer."""
PREFIX = "simulated:"
MODELS = (
    *(
        FakeModel(f"{PREFIX}{percent}", digest=sha256(b"%d" % percent))
        for percent in (100, 80, 40, 0)
    ),
    # One that reasons and lets nobody turn it off, and one that this machine has no memory for.
    FakeModel(f"{PREFIX}60", sha256(b"60"), ("completion", "thinking"), always_thinks=True),
    FakeModel(f"{PREFIX}huge", sha256(b"huge"), fits=False),
)
NOT_THERE = "src/not_there.txt"
"""The file that a wrong plan names."""


def change_set(case: Case, solution: Solution) -> dict[str, Any]:
    """The change that takes the repository of the case to one of its solutions."""
    return between(case.folder / "repository", case.folder / solution, case.deleted(solution))


def between(before: Path, after: Path, deleted: Iterable[str] = ()) -> dict[str, Any]:
    """The change from one folder to another, which only has the files that are not the same."""
    changes: list[dict[str, Any]] = [{"action": "delete", "path": path} for path in deleted]
    for path in sorted(p for p in after.rglob("*") if p.is_file()):
        name = str(path.relative_to(after))
        text, there = path.read_text(encoding="utf-8"), before / name
        old = there.read_text(encoding="utf-8") if there.exists() else None
        if old is None:
            changes.append({"action": "create", "path": name, "content": text})
        elif old != text:
            changes.append({"action": "modify", "path": name, "edits": [edit(old, text)]})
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
        step = {"title": "Do it", "description": "Do what was asked.", "files": [*self.files]}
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


# ---------- models that know a part of the cases ----------


class Models:
    """The models ``simulated:<percent>``, which get that part of the cases right.

    Which ones they are depends only on the names, so another run gives the same results. The
    model is right or wrong in everything it is asked about a case, by any agent.
    """

    def __init__(self, cases: Iterable[Case], steps: Iterable[StepCase] = ()) -> None:
        self._steps = tuple(steps)
        self._solvers = {
            case.id: (case, Solver(case), Solver(case, "wrong"))
            for case in (*cases, *(step.case for step in self._steps))
        }

    def __call__(self, request: Mapping[str, Any]) -> FakeAnswer:
        if "format" not in request:
            return PLAIN
        text = given(request)
        found = next((known for known in self._solvers.values() if known[0].request in text), None)
        if found is None:
            return FakeAnswer(error="this is not the request of a case", status=500)
        case, *solvers = found
        agent, last_step = AGENT_SCHEMAS[request["format"]["title"]]
        name = str(request["model"])
        right = solves(name, case.id)
        step = self._step(case, agent, text)
        if agent == "planner":
            answer = solvers[not right].answer(agent, last_step, request)
            if not right and "plan" in answer:
                answer["plan"]["steps"][0]["files"].append(NOT_THERE)
        elif agent == "executor" and step is not None:
            answer = {"change_set": self._corrected(step)}
        elif agent == "executor":
            answer = solvers[not right].answer(agent, last_step, request)
        else:
            answer = _of_step(step, agent, right) if step else OTHERS[agent]
        thinking = "Let me see." if name in REASONING else ""
        return FakeAnswer(text=json.dumps(answer, indent=1), thinking=thinking)

    def _step(self, case: Case, agent: str, text: str) -> StepCase | None:
        """The case of a step with the change that this request shows, or that it corrects."""
        steps = [step for step in self._steps if step.case.id == case.id]
        if agent == "executor":
            title = "correction"
            return next(
                (s for s in steps if s.agent == "debugger" and s.example[title]["title"] in text),
                None,
            )
        alike = [(_in_common(step, text), step) for step in steps if step.agent == agent]
        return max(alike, key=lambda found: found[0])[1] if alike else None

    @staticmethod
    def _corrected(step: StepCase) -> dict[str, Any]:
        return between(step.folder / "broken", step.case.folder / "reference")


REASONING = tuple(model.name for model in MODELS if "thinking" in model.capabilities)


def solves(model: str, case: str) -> bool:
    percent = int(model.removeprefix(PREFIX))
    return int(sha256(f"{model} {case}".encode())[:8], 16) % 100 < percent


def _in_common(step: StepCase, text: str) -> int:
    lines = {
        line
        for item in step.request().get("context", ())
        for line in str(item["content"]).splitlines()
        if line.strip()
    }
    return sum(line in text for line in lines)


def _of_step(step: StepCase, agent: str, right: bool) -> dict[str, Any]:
    """The example of the case, or what is wrong in it."""
    nothing: Mapping[str, Any] = OTHERS[agent]
    if agent == "memory":
        return dict(step.example)
    if right:
        return {OUTCOMES[agent]: step.example} if step.example else dict(nothing)
    if step.expected:
        return dict(nothing)
    if agent == "reviewer":
        finding = {"category": "quality", "severity": "high", "message": "This is not right."}
        return {"review": {"summary": "It is wrong.", "findings": [finding]}}
    readme = (step.case.folder / "repository/README.md").read_text(encoding="utf-8")
    note = [edit(readme, f"{readme}\nSomething changed.\n")]
    change = {"action": "modify", "path": "README.md", "edits": note}
    return {"change_set": {"summary": "A note.", "changes": [change]}}


# ---------- in the place of Ollama ----------

ROOT = "/simulated"


def server(folder: Path) -> Server:
    """A program that answers for these models, to run in the zone where Ollama would be.

    ``folder`` gets a copy of what it reads: a zone sees nothing of a personal folder, and that is
    where a checkout usually is.
    """
    # The user of the zone has to read it, whatever the permissions of the checkout are.
    folder.mkdir(mode=0o755, parents=True, exist_ok=True)
    folder.chmod(0o755)
    for source in (Path(__file__).parent, CASES):
        copy = folder / source.name
        if copy.exists():
            shutil.rmtree(copy)
        copy.mkdir()
        copy.chmod(0o755)
        copy_into(source, copy)
    start = f"import sys; sys.path.insert(0, {ROOT!r}); import docgen_eval.simulated as models"
    return Server(
        argv=(f"{PROGRAMS}/python3", "-I", "-B", "-c", f"{start}; models.main()"),
        binds=(Bind(folder, ROOT),),
        environment=ENVIRONMENT,
        simulated=True,
    )


def main() -> int:
    cases = load_all()
    answers = Models(cases.values(), load_steps(cases).values())
    return serve(answers, MODELS, (LOOPBACK, 11434))


# ---------- one case, for the program of the fake Ollama ----------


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
