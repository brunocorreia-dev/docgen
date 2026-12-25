"""The list of the cases, closed before the first real model (plan, section 5.3).

It says which cases are kept for the end and the hash of every one. What is not on it does not run,
so neither does the repository of somebody else, nor a case that was changed on the way.
"""

import hashlib
import json
from collections.abc import Iterable, Mapping
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any, Self

from docgen_eval.case import CASES, Case, set_sha256

FROZEN = CASES / "frozen.json"
RESERVED = {"A": 2, "B": 1, "C": 1}
"""How many cases of each group nobody sees a result of before the last phase."""


class FrozenError(Exception):
    """What was asked goes against the list of the cases."""


@dataclass(frozen=True)
class Listed:
    group: str
    reserved: bool
    sha256: str
    asked_sha256: str


@dataclass(frozen=True)
class Correction:
    """A check that was wrong. The case asks the same, and is judged again."""

    case: str
    before: str
    after: str
    reason: str


@dataclass(frozen=True)
class Frozen:
    seed: str
    cases: Mapping[str, Listed]
    """In the order of the draw, by group. The first ones are the reserved."""
    steps: Mapping[str, str]
    """Hash of each case of a step, by its name."""
    corrections: tuple[Correction, ...] = ()

    @classmethod
    def load(cls, path: Path = FROZEN) -> Self:
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            return cls(
                seed=data["seed"],
                cases={name: Listed(**about) for name, about in data["cases"].items()},
                steps=data["steps"],
                corrections=tuple(Correction(**one) for one in data["corrections"]),
            )
        except (OSError, ValueError, KeyError, TypeError) as error:
            raise FrozenError(f"the list of the cases cannot be read: {error!r}") from error

    def write(self, path: Path) -> None:
        path.write_text(json.dumps(asdict(self), indent=2, ensure_ascii=False) + "\n", "utf-8")

    @property
    def reserved(self) -> tuple[str, ...]:
        return tuple(name for name, about in self.cases.items() if about.reserved)

    @property
    def development(self) -> tuple[str, ...]:
        return tuple(name for name, about in self.cases.items() if not about.reserved)

    def problems(self, cases: Mapping[str, Case], steps: Mapping[str, str]) -> list[str]:
        """What is not as it was when the list was closed."""
        found = [f"{name}: not on the list" for name in sorted(cases.keys() - self.cases.keys())]
        for name, listed in self.cases.items():
            case = cases.get(name)
            if case is None:
                found.append(f"{name}: it is on the list and is not here")
            elif (case.group, case.sha256, case.asked_sha256) != (
                *(listed.group, listed.sha256, listed.asked_sha256),
            ):
                found.append(f"{name}: not the case that was closed")
        changed = {name for name, _ in self.steps.items() ^ steps.items()}
        return found + [f"{name}: not the step that was closed" for name in sorted(changed)]

    def correct(self, case: Case, reason: str) -> Self:
        """Takes a case whose checks were corrected. What it asks has to be the same."""
        listed = self.cases.get(case.id)
        if listed is None or listed.asked_sha256 != case.asked_sha256:
            raise FrozenError(f"{case.id}: only the checks of a case may be corrected")
        if listed.sha256 == case.sha256 or not reason.strip():
            raise FrozenError(f"{case.id}: a correction needs a change and a reason")
        done = Correction(case.id, listed.sha256, case.sha256, reason)
        now = Listed(listed.group, listed.reserved, case.sha256, case.asked_sha256)
        return type(self)(
            seed=self.seed,
            cases={name: now if name == case.id else one for name, one in self.cases.items()},
            steps=self.steps,
            corrections=(*self.corrections, done),
        )


def draw(cases: Iterable[Case], seed: str | None = None) -> dict[str, Listed]:
    """Which cases are kept for the end, by group.

    The seed is the hash of the cases when nobody gives another one. Whoever repeats the draw gets
    the same list, and to get another one a case has to change.
    """
    cases = list(cases)
    seed = seed or set_sha256(cases)
    listed = {}
    for group, kept in RESERVED.items():
        drawn = sorted(
            (case for case in cases if case.group == group),
            key=lambda case: hashlib.sha256(f"{seed} {case.id}".encode()).hexdigest(),
        )
        for place, case in enumerate(drawn):
            listed[case.id] = Listed(group, place < kept, case.sha256, case.asked_sha256)
    return listed


def summary(frozen: Frozen) -> dict[str, Any]:
    """What may be known of the reserved cases while the prompts are adjusted: how many there are,
    and of which group."""
    return {
        group: {
            "development": [n for n in frozen.development if frozen.cases[n].group == group],
            "reserved": sum(frozen.cases[n].group == group for n in frozen.reserved),
        }
        for group in RESERVED
    }
