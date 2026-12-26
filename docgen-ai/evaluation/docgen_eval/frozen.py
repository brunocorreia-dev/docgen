"""The list of the cases, closed before the first real model (plan, section 5.3).

It says which cases are kept for the end and the hash of every one. What is not on it does not run,
so neither does the repository of somebody else, nor a case that was changed on the way. A step of
a single agent shows the case that it was taken from, so none may be of a case that is kept.
"""

import hashlib
import json
from collections import Counter
from collections.abc import Iterable, Iterator, Mapping
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any, Self

from docgen_eval.case import CASES, Case, set_sha256
from docgen_eval.evaluation import Attempt, Key
from docgen_eval.steps import AGENTS, StepCase

FROZEN = CASES / "frozen.json"
RESERVED = {"A": 2, "B": 1, "C": 1}
"""How many cases of each group nobody sees a result of before the last phase."""
LAST_PHASE = "classification"
"""The only set with the reserved cases. It belongs to the end of B8.2."""
ANY = "?"
"""In the place of the name of a case, when nobody knows which one it was."""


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
        """Whole, or not at all: until then the list that there was stays."""
        partial = path.with_name(f"{path.name}.partial")
        try:
            text = json.dumps(asdict(self), indent=2, ensure_ascii=False) + "\n"
            partial.write_text(text, "utf-8")
            partial.replace(path)
        finally:
            partial.unlink(missing_ok=True)

    @property
    def reserved(self) -> tuple[str, ...]:
        return tuple(name for name, about in self.cases.items() if about.reserved)

    @property
    def development(self) -> tuple[str, ...]:
        return tuple(name for name, about in self.cases.items() if not about.reserved)

    def keeps(self, case: Case) -> bool:
        """Whether no real model may have it before the last phase."""
        return self._kept(case.id, case.asked_sha256) is not None

    def _kept(self, name: str, asked: str | None = None) -> str | None:
        """Which of the reserved cases this one is, if it is one. The same request about the same
        repository is the same case, whatever its name."""
        return next(
            (kept for kept in self.reserved if asked == self.cases[kept].asked_sha256), None
        ) or (name if name in self.reserved else None)

    def problems(self, cases: Mapping[str, Case], steps: Mapping[str, StepCase]) -> list[str]:
        """Why nobody may work with this list: what is not as it was when it was closed, and what
        would show a case that it keeps. It does not say which case that is."""
        found = [f"{name}: not on the list" for name in sorted(cases.keys() - self.cases.keys())]
        for name, listed in self.cases.items():
            case = cases.get(name)
            if case is None:
                found.append(f"{name}: it is on the list and is not here")
            elif (case.group, case.sha256, case.asked_sha256) != (
                *(listed.group, listed.sha256, listed.asked_sha256),
            ):
                found.append(f"{name}: not the case that was closed")
        hashes = {name: step.sha256 for name, step in steps.items()}
        changed = {name for name, _ in self.steps.items() ^ hashes.items()}
        found += [f"{name}: not the step that was closed" for name in sorted(changed)]
        groups = {name: about.group for name, about in self.cases.items()}
        if set(_drawn(groups, self.seed)) != {(n, one.reserved) for n, one in self.cases.items()}:
            found.append("the reserved cases are not the ones of the seed")
        if shown := sorted(name for name, step in steps.items() if self.keeps(step.case)):
            many = f"{len(shown)} steps show" if len(shown) > 1 else "1 step shows"
            found.append(f"{many} a reserved case before the last phase: {', '.join(shown)}")
        return found

    def opened(self, key: Key, attempt: Attempt) -> str | None:
        """Which of the cases that are reserved now an attempt may have shown, if it is one of
        them. Whether it has a result says nothing about that.

        An old record only names the case, and only when the attempt ended. A step that was cut
        does not say which one it was taken from, so it may have been any of them.
        """
        if attempt.end.get("shown") is False:
            return None
        if attempt.exposure:
            return self._kept(attempt.exposure.source, attempt.exposure.asked)
        source = attempt.end.get("source") or (key.case if key.case in self.cases else None)
        return self._kept(source) if source else ANY

    def shown(self, had: Iterable[tuple[Key, Attempt]]) -> list[tuple[Key, Attempt]]:
        """Of what real models had, or may have had, the attempts before the last phase that
        showed a case that is reserved now. There are none, unless the list changed after them."""
        return [
            (key, attempt)
            for key, attempt in had
            if key.set != LAST_PHASE and self.opened(key, attempt)
        ]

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
    found = {case.id: case for case in cases}
    groups = {name: case.group for name, case in found.items()}
    return {
        name: Listed(groups[name], kept, found[name].sha256, found[name].asked_sha256)
        for name, kept in _drawn(groups, seed or set_sha256(list(found.values())))
    }


def _drawn(groups: Mapping[str, str], seed: str) -> Iterator[tuple[str, bool]]:
    """The names in the order of the draw, and whether each one is kept."""
    for group, kept in RESERVED.items():
        names = sorted(
            (name for name, its in groups.items() if its == group),
            key=lambda name: hashlib.sha256(f"{seed} {name}".encode()).hexdigest(),
        )
        yield from ((name, place < kept) for place, name in enumerate(names))


def close(
    cases: Mapping[str, Case], steps: Mapping[str, StepCase], seed: str | None = None
) -> Frozen:
    """A new list, with every case and every step of the plan.

    If the draw keeps a case that has steps, there is no list. They are not left out, and nobody
    looks for another seed: then the steps would say which cases may be kept.
    """
    seed = seed or set_sha256(list(cases.values()))
    hashes = {name: step.sha256 for name, step in steps.items()}
    frozen = Frozen(seed, draw(cases.values(), seed), hashes)
    there = Counter(step.agent for step in steps.values())
    if wrong := [
        f"{agent}: {there[agent]} steps, and the plan has {number}"
        for agent, number in AGENTS.items()
        if there[agent] != number
    ]:
        raise FrozenError("; ".join(wrong))
    if problems := frozen.problems(cases, steps):
        raise FrozenError(
            f"{'; '.join(problems)}. The list did not change: make them again of the cases that "
            f"this draw leaves ({', '.join(frozen.development)}), record them and draw with the "
            "same seed"
        )
    return frozen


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
