"""The cases of one step of one agent (plan, sections 4 and 5.1).

Each one has a request that DocGen really sent, recorded once, and what is right to answer. The
request is the one of the engine's API, and not the text the model reads, so the same case serves
to compare two versions of a prompt.
"""

import json
import tomllib
from collections.abc import Mapping
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Literal, Self

from docgen_eval.case import CASES, Case, CaseError, copy_into
from docgen_eval.manifest import committed, digest, tree_sha256

STEPS = CASES / "steps"
AGENTS = {
    "planner": 8,
    "executor": 8,
    "reviewer": 12,
    "debugger": 6,
    "documenter": 4,
    "memory": 4,
}
"""How many cases each agent has."""
FIELDS = {
    "planner": (),
    "executor": (),
    "reviewer": ("path", "says"),
    "debugger": ("path", "says"),
    "documenter": ("path", "has", "lacks"),
    "memory": (),
}
"""What ``expected`` may say, by agent. Without it, the right thing for a reviewer is to find
nothing, and for a documenter to change nothing."""
STANDS_FOR = {
    "title": "[the title of the correction]",
    "description": "[the description of the correction]",
}
"""What the simulated debugger said when the request to correct it was recorded."""
NEW_EVERY_TIME = ("operation_id", "model")
"""What a recorded request does not have, because it is not of the case."""


@dataclass(frozen=True)
class StepCase:
    id: str
    folder: Path = field(repr=False)
    agent: str
    case: Case
    applied: Literal["reference", "wrong", "broken"] | None
    """What had been changed when the agent was asked: a solution of the case, or the folder
    ``broken`` of this one."""
    expected: Mapping[str, Any]
    example: Mapping[str, Any] = field(repr=False)
    """An answer that is right, to try the case. The model never sees it."""
    sha256: str
    """Of what is asked, what was there and what is right. The checks of the case are not in it:
    they may be corrected, and the case has a hash of its own."""
    asked_sha256: str
    """Of what the model gets. A correction of what is expected does not change it."""

    @classmethod
    def load(cls, folder: Path, cases: Mapping[str, Case], *, recorded: bool = True) -> Self:
        """``recorded`` is false only to record it."""
        try:
            data = tomllib.loads((folder / "step.toml").read_text(encoding="utf-8"))
            name = data.pop("case")
            case = cases[name] if name in cases else Case.load(CASES / "material" / name)
            tree, applied = committed(folder), data.pop("applied", None)
            solved = applied is not None and applied != "broken"
            there = {
                "case": case.asked_sha256,
                "applied": tree_sha256(committed(case.folder / applied)) if solved else None,
            }
            step = cls(
                id=folder.name,
                folder=folder,
                agent=data.pop("agent"),
                case=case,
                applied=applied,
                expected=data.pop("expected", {}),
                example=data.pop("example", {}),
                sha256=digest({"step": tree_sha256(tree), **there}),
                asked_sha256=tree_sha256({k: v for k, v in tree.items() if k.endswith(".json")}),
            )
        except (OSError, tomllib.TOMLDecodeError, KeyError, TypeError) as error:
            raise CaseError(f"step {folder.name}: {error!r}") from error
        step._check(data, recorded)
        return step

    def _check(self, unknown: Mapping[str, Any], recorded: bool) -> None:
        problems = [f"unknown field {name}" for name in unknown]
        problems += [f"unknown field {n}" for n in self.expected if n not in FIELDS[self.agent]]
        if self.applied == "broken" and not (self.folder / "broken").is_dir():
            problems.append("there is no broken folder")
        for name in ("request", *(["correction"] if self.agent == "debugger" else [])):
            if recorded and not (self.folder / f"{name}.json").is_file():
                problems.append(f"there is no {name}.json: record it")
            # Whether a case is kept for the end depends on where the request really came from.
            elif recorded and self.request(name).get("request") != self.case.request:
                problems.append(f"{name}.json is of another case: record it again")
        if problems:
            raise CaseError(f"step {self.id}: {'; '.join(problems)}")

    def request(self, name: str = "request") -> dict[str, Any]:
        """The body as DocGen sent it, without what is new in every request."""
        body: dict[str, Any] = json.loads((self.folder / f"{name}.json").read_bytes())
        return body

    def write(self, folder: Path) -> None:
        """The repository as it was when the agent was asked, in a new folder."""
        folder.mkdir(mode=0o700)
        self.case.write_repository(folder)
        if self.applied == "broken":
            copy_into(self.folder / "broken", folder)
        elif self.applied is not None:
            self.case.solve(folder, self.applied)


def load_steps(
    cases: Mapping[str, Case], folder: Path = STEPS, *, recorded: bool = True
) -> dict[str, StepCase]:
    found = sorted(path.parent for path in folder.glob("*/step.toml"))
    return {path.name: StepCase.load(path, cases, recorded=recorded) for path in found}
