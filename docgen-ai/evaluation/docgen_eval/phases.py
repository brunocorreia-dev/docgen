"""What runs in each phase of B8.1, what comes next and when it stops (plan, 11.2 and 11.3).

Nothing is remembered apart from the record of the executions. After a break, or on another
machine, the same command goes on from where the phase was.
"""

import tomllib
from collections.abc import Callable, Iterable, Iterator, Mapping, Sequence
from dataclasses import dataclass
from pathlib import Path
from statistics import median
from typing import Any, Literal, Self, get_args

from docgen_eval.evaluation import Executions, Key, Outcome
from docgen_eval.frozen import Frozen
from docgen_eval.provider import NOT_LOADED, OUT_OF_MEMORY
from docgen_eval.rates import conformity

CANDIDATES = Path(__file__).resolve().parent.parent / "models.toml"

Phase = Literal["F1", "F2", "F3", "F4"]
PHASES: tuple[Phase, ...] = get_args(Phase)
HOURS: Mapping[Phase, float] = {"F1": 4.4, "F2": 4.9, "F3": 2.4, "F4": 1.6}
"""The longest that the plan estimates for each phase."""
OVER = 1.5
"""How many times that a phase may take before a person has to look."""
SMOKE = 2
"""Cases of F1, the first ones of the draw, so nobody chose them."""
REPETITIONS = 3


class PhaseError(Exception):
    """The phase does not begin, or does not go on, until a person acts."""


@dataclass(frozen=True)
class Candidates:
    small: tuple[str, ...]
    medium: tuple[str, ...]
    """They only take part in F1. What comes after it is a decision of the author."""

    @classmethod
    def load(cls, path: Path = CANDIDATES) -> Self:
        names = tomllib.loads(path.read_text(encoding="utf-8"))
        return cls(small=tuple(names["small"]), medium=tuple(names["medium"]))


@dataclass(frozen=True)
class Phases:
    evaluation: str
    executions: Executions
    frozen: Frozen
    steps: Sequence[str]
    candidates: Candidates
    configuration: Callable[[str, bool], str]
    """The name in the record of a model, observed or controlled."""

    @property
    def smoke(self) -> tuple[str, ...]:
        return self.frozen.development[:SMOKE]

    # ---------- what each one runs ----------

    def keys(self, phase: Phase) -> list[Key]:
        cases = self.frozen.development
        match phase:
            case "F1":
                models = (*self.candidates.small, *self.candidates.medium)
                return self._baseline(self.smoke, models)
            case "F2":
                return self._baseline(cases[SMOKE:], self.survivors())
            case "F3":
                again = range(2, REPETITIONS + 1)
                reference = [self.reference()]
                return [key for n in again for key in self._baseline(cases, reference, n)]
            case "F4":
                name = self.configuration(self.reference(), True)
                every = (*cases, *self.steps)
                return [Key(self.evaluation, "controlled", name, case, 1) for case in every]

    def _baseline(
        self, cases: Iterable[str], models: Iterable[str], repetition: int = 1
    ) -> list[Key]:
        """A case with every model before the next one: if the session ends, what there is of each
        model can be compared. The triage is the first repetition of the baseline."""
        names = [self.configuration(model, False) for model in models]
        return [
            Key(self.evaluation, "baseline", name, case, repetition)
            for case in cases
            for name in names
        ]

    # ---------- what the record says ----------

    def ends(self, keys: Iterable[Key]) -> dict[Key, Mapping[str, Any]]:
        results = {key: self.executions.result(key) for key in keys}
        return {key: end for key, end in results.items() if end is not None}

    def eliminated(self, model: str) -> str | None:
        """Why a model does not go on after F1. It says nothing of another computer."""
        keys = self._baseline(self.smoke, [model])
        ends = self.ends(keys).values()
        for reason in (NOT_LOADED, OUT_OF_MEMORY):
            if any(end["failure"] == reason for end in ends):
                return reason
        if len(ends) == len(keys) and all(end["ended"] == "time" for end in ends):
            return "hardware: no execution ended in time"
        return None

    def survivors(self) -> list[str]:
        return [model for model in self.candidates.small if self.eliminated(model) is None]

    def reference(self) -> str:
        """The small model with the most right tasks in the triage, then with the best conformity,
        and then the one that took less time."""
        survivors = self.survivors()
        if not survivors:
            raise PhaseError("no small model finishes a task in this hardware")
        return max(survivors, key=self._merit)

    def _merit(self, model: str) -> tuple[Any, ...]:
        ends = self.ends(self._baseline(self.frozen.development, [model]))
        follows = conformity({key.case: [end] for key, end in ends.items()})
        seconds = [end["seconds"]["total"] for end in ends.values() if "seconds" in end]
        return (
            sum(end["success"] for end in ends.values()),
            -1 if follows is None else follows,
            -median(seconds) if seconds else 0,
        )

    def pending(self, phase: Phase) -> list[Key]:
        return self.executions.pending(self.keys(phase))

    def hours(self, phase: Phase) -> float:
        """What the phase already took, with the attempts that were lost."""
        attempts = (a for key in self.keys(phase) for a in self.executions.attempts(key))
        return sum(attempt.hours for attempt in attempts)

    def limit(self, phase: Phase) -> float:
        return OVER * HOURS[phase] + self.executions.more(self.evaluation, phase)

    # ---------- running ----------

    def run(
        self,
        phase: Phase,
        execute: Callable[[Sequence[Key]], Iterable[tuple[Key, Outcome]]],
    ) -> Iterator[tuple[Key, Outcome]]:
        for before in PHASES[: PHASES.index(phase)]:
            if self.pending(before):
                raise PhaseError(f"{phase} comes after {before}, which did not end")
        for key in self.keys(phase):
            if self.executions.pending([key]) and self.hours(phase) > self.limit(phase):
                raise PhaseError(
                    f"{phase} took more than {self.limit(phase):.1f} hours: see why, and give it "
                    "more time if that is right"
                )
            yield from execute([key])
