"""What runs in each phase of B8.1, what comes next and when it stops (plan, 11.2 and 11.3).

Nothing is remembered apart from the record of the executions. After a break, or on another
machine, the same command goes on from where the phase was.
"""

import tomllib
from collections.abc import Callable, Iterable, Iterator, Mapping, Sequence
from dataclasses import dataclass
from datetime import timedelta
from fractions import Fraction
from pathlib import Path
from statistics import median
from typing import Any, Literal, Self, get_args

from docgen_eval.configurations import way_of
from docgen_eval.evaluation import EvaluationError, Executions, Key, Outcome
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
    processor: Callable[[Mapping[str, Any]], str] = lambda _: "this one"
    """Where the execution of a result ran."""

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
        merits = {model: self._merit(model) for model in survivors}
        best = [model for model in survivors if merits[model] == max(merits.values())]
        return best[0] if len(best) == 1 else self._fastest(best)

    def _triage(self, model: str) -> dict[str, Mapping[str, Any]]:
        """The results of a model in the first repetition, by case."""
        found = self.ends(self._baseline(self.frozen.development, [model]))
        ends = {key.case: end for key, end in found.items()}
        if len({way_of(end) for end in ends.values()} - {None}) > 1:
            raise PhaseError(
                f"{model} was in the memory of the video card in some cases of the triage and not "
                "in others. These are separate results, so nothing says how it did"
            )
        return ends

    def _merit(self, model: str) -> tuple[int, Fraction]:
        ends = self._triage(model)
        follows = conformity({case: [end] for case, end in ends.items()})
        right = sum(end["success"] for end in ends.values())
        return right, Fraction(-1) if follows is None else follows

    def _fastest(self, models: Sequence[str]) -> str:
        """By the cases that all of them ran in the same processor, because the time of one does
        not hold for another (plan, 9.1). If the times are the same, the first in the list."""
        timed = [
            {
                case: (self.processor(end), end["seconds"]["total"])
                for case, end in self._triage(model).items()
                if "seconds" in end
            }
            for model in models
        ]
        alike = [
            case
            for case in set.intersection(*map(set, timed))
            if len({found[case][0] for found in timed}) == 1
        ]
        if not alike:
            # A result is not made again to have another time (plan, 6.4).
            raise PhaseError(
                f"{' and '.join(models)} did equally well and never had a case in the same "
                "processor, so nothing says which one is the reference"
            )
        middle = [median(found[case][1] for case in alike) for found in timed]
        return models[middle.index(min(middle))]

    def pending(self, phase: Phase) -> list[Key]:
        return self.executions.pending(self.keys(phase))

    # ---------- its time ----------

    def _phase_of(self, key: Key) -> Phase | None:
        """By what an execution is for, whatever the configuration was. If a model, the DocGen or
        the reference changes, the executions are others and the phase goes on being the same."""
        if key.evaluation == self.evaluation:
            match key.set, key.repetition:
                case "baseline", 1:
                    return "F1" if key.case in self.smoke else "F2"
                case "baseline", _:
                    return "F3"
                case "controlled", _:
                    return "F4"
        return None

    def hours(self, phase: Phase) -> float:
        """What the phase already took in this evaluation, with the attempts that were lost and
        the ones that do not count any more."""
        attempts = (a for key, a in self.executions.all() if self._phase_of(key) == phase)
        return sum(attempt.hours for attempt in attempts)

    def limit(self, phase: Phase) -> float:
        """What it may take: once and a half what the plan estimates, and what a person gave."""
        return OVER * HOURS[phase] + self.executions.more(self.evaluation, phase)

    def _left(self, phase: Phase) -> timedelta:
        """Of its time. The record has milliseconds, and the product of two decimals is not exact:
        what is compared is rounded to what can be told apart."""
        return timedelta(hours=self.limit(phase)) - timedelta(hours=self.hours(phase))

    def out_of_time(self, phase: Phase) -> bool:
        """Whether the phase passed its limit, or reached it with something left to run."""
        left = self._left(phase)
        return left < timedelta() or (not left and bool(self.pending(phase)))

    def _check(self, phase: Phase) -> None:
        """Raises if a person has to act before anything else begins (plan, 11.3). What stopped the
        evaluation is said first, because more time does not correct it."""
        if reason := self.executions.stopped(self.evaluation):
            raise EvaluationError(reason)
        if self.out_of_time(phase):
            much = "more than" if self._left(phase) else "all of"
            raise PhaseError(
                f"{phase} took {much} the time it has: {self.hours(phase):.2f} hours, of "
                f"{self.limit(phase):.2f}. Its results are kept, and nothing else begins. See why, "
                f"and give it more time if that is right: extend {phase} --hours H --reason R"
            )

    # ---------- running ----------

    def run(
        self,
        phase: Phase,
        execute: Callable[[Sequence[Key]], Iterable[tuple[Key, Outcome]]],
    ) -> Iterator[tuple[Key, Outcome]]:
        """Goes on with a phase. ``execute`` runs the keys and says what became of each attempt
        before another one begins, so the time is seen before all of them: also before a new
        attempt of the same execution, and after the last one of the phase."""
        for before in PHASES[: PHASES.index(phase)]:
            if self.pending(before):
                raise PhaseError(f"{phase} comes after {before}, which did not end")
            self._check(before)
        self._check(phase)
        for key in self.keys(phase):
            for ran in execute([key]):
                yield ran
                self._check(phase)
