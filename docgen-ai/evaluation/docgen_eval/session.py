"""The evaluator at work: what is open during a session, and what it refuses to begin with.

Everything that runs goes through here, with the simulated provider or with a real one. The list of
the cases, the zones and the product are checked before the first execution, and not only once.
"""

import contextlib
import dataclasses
import itertools
import shutil
from collections.abc import Iterable, Iterator, Mapping
from dataclasses import asdict, dataclass, field
from pathlib import Path
from types import TracebackType
from typing import Any, Self

from docgen_eval import environment, f0
from docgen_eval.case import Case, load_all
from docgen_eval.configurations import Identity
from docgen_eval.docgen import START
from docgen_eval.evaluation import (
    Exposure,
    Key,
    Outcome,
    Workplace,
    evaluation_id,
    evaluator_sha256,
    outcome_of,
)
from docgen_eval.execute import Configuration, Trial, published_judgement, verdict
from docgen_eval.execution import (
    CONTEXT_WINDOW,
    PROGRAMS_OF_CASES,
    Bounds,
    Conditions,
    Stage,
)
from docgen_eval.facts import Facts
from docgen_eval.fake_ollama import VERSION
from docgen_eval.frozen import FROZEN, LAST_PHASE, Frozen, FrozenError
from docgen_eval.grading import grade_change
from docgen_eval.inference import Inference, Room, Server
from docgen_eval.journal import Journal, private_folder, remove_left
from docgen_eval.judge import Judge
from docgen_eval.measures import machine
from docgen_eval.phases import Candidates, Phases
from docgen_eval.product import Product
from docgen_eval.provider import Provider
from docgen_eval.publishing import FACTS
from docgen_eval.relay import NOBODY
from docgen_eval.step_trial import STEP_SECONDS, StepTrial
from docgen_eval.steps import StepCase, load_steps
from docgen_eval.witness import NotConfirmedError, Witness
from docgen_eval.zone import HOME, TEMPORARY, WORK, Area, Machine, ZoneError


class SessionError(Exception):
    """The evaluator refuses to work like this."""


@dataclass(frozen=True)
class Setting:
    """What a session needs to know, and what it may use."""

    folder: Path
    """Of the evaluator alone: the records, and what the model received and answered."""
    product: Product
    server: Server
    bounds: Bounds = field(default_factory=Bounds)
    room: Room = field(default_factory=Room)
    frozen: Path = FROZEN


class Session:
    def __init__(self, setting: Setting) -> None:
        self.setting = setting
        self.cases: dict[str, Case] = load_all()
        self.steps: dict[str, StepCase] = load_steps(self.cases)
        self.frozen = Frozen.load(setting.frozen)
        self.machine = Machine.with_programs(PROGRAMS_OF_CASES)
        self.judge = Judge(self.machine)
        self.configurations: dict[str, Configuration] = {}
        self._names: dict[tuple[str, bool], str] = {}
        self._stack = contextlib.ExitStack()

    # ---------- opening ----------

    def __enter__(self) -> Self:
        if problems := self.frozen.problems(self.cases, self.steps):
            raise SessionError("; ".join(problems))
        with contextlib.ExitStack() as stack:
            self._open(stack)
            self._stack = stack.pop_all()
        return self

    def __exit__(
        self,
        kind: type[BaseException] | None,
        error: BaseException | None,
        trace: TracebackType | None,
    ) -> None:
        self._stack.__exit__(kind, error, trace)

    def _open(self, stack: contextlib.ExitStack) -> None:
        setting = self.setting
        self.workplace = stack.enter_context(contextlib.closing(Workplace(setting.folder)))
        self.facts = Facts(Journal(setting.folder / FACTS))
        # A draw that was made in another folder did not know of the results of this one.
        if shown := self.frozen.shown(self.facts.of_real_models(self.workplace.executions)):
            raise SessionError(
                "a real model already had what is reserved now, or nobody can say that it did not "
                f"({self.facts.explained(shown)}): this list and these results do not go "
                "together. Bring back the list that they had"
            )
        remove_left(setting.folder / "session")
        self._place = private_folder(setting.folder / "session")
        stack.callback(shutil.rmtree, self._place, ignore_errors=True)
        inference = Inference(
            setting.server, self.machine, setting.folder / "inference", setting.room
        )
        if wrong := self.check(inference):
            raise SessionError("; ".join(f"{zone} zone: {what}" for zone, what in wrong))
        self.inference = stack.enter_context(inference)
        self.version = self.provider.version()
        simulated = setting.server.simulated
        self.evaluation = self._identity(self.version, simulated)
        self.f0_passed = simulated or f0.passed(
            self._identity(VERSION, True), self.cases, self.steps
        )

    def _identity(self, ollama: str, simulated: bool) -> str:
        setting = self.setting
        return evaluation_id(
            cases={name: case.asked_sha256 for name, case in self.cases.items()}
            | {name: step.asked_sha256 for name, step in self.steps.items()},
            evaluator=evaluator_sha256(),
            limits={
                "product": asdict(setting.bounds),
                "judge": asdict(self.judge.limits),
                "inference": asdict(setting.room),
                "step": STEP_SECONDS,
            },
            # The simulated one says the version of the real one, and is never taken for it.
            ollama=f"{'simulated ' if simulated else ''}{ollama}",
        )

    @property
    def provider(self) -> Provider:
        return self.inference.provider

    # ---------- the zones ----------

    def check(self, inference: Inference) -> list[tuple[str, str]]:
        """What is wrong with the zones of this session. Nothing, if it can go on (10.2)."""
        return [
            *(("product", what) for what in self._check_product()),
            *(("judge", what) for what in self._check_judge()),
            *(("inference", what) for what in inference.check(self._place / "inference")),
        ]

    def _check_product(self) -> list[str]:
        bounds, case = self.setting.bounds, next(iter(self.cases.values()))
        # Ollama is not there yet, and only the relay would say it with these words.
        nobody = self._place / "nobody.sock"
        with Stage(case, self._conditions("none", nobody), self._place / "product") as stage:
            stage.zone.stop()
            return environment.defects(
                stage.zone.spec,
                (HOME, TEMPORARY, f"{WORK}/data", START),
                (TEMPORARY, bounds.disk),
                self._place / "hidden",
                {11434: NOBODY},
            )

    def _check_judge(self) -> list[str]:
        place = private_folder(self._place / "judge")
        tools = place / "tools"
        tools.mkdir()
        with Area(place / "area", self.judge.disk) as area:
            for name in ("home", "temporary"):
                area.folder_for(name, self.judge.uid)
            return environment.defects(
                self.judge.spec(area.folder, tools),
                (HOME, TEMPORARY),
                (TEMPORARY, self.judge.disk),
                self._place / "hidden",
            )

    # ---------- what is measured ----------

    def _conditions(self, model: str, ollama: Any = None) -> Conditions:
        return Conditions(
            product=self.setting.product,
            model=model,
            ollama=ollama or self.provider.address,
            machine=self.machine,
            bounds=self.setting.bounds,
        )

    def configuration(self, model: str, controlled: bool = False) -> str:
        """The name in the record of a model, observed or controlled. The first time in a session,
        gets to know it and writes down what is known."""
        if (model, controlled) not in self._names:
            self._names[model, controlled] = self._configure(model, controlled)
        return self._names[model, controlled]

    def _configure(self, model: str, controlled: bool) -> str:
        known = self.provider.describe(model)
        witness = Witness(self.provider, model, known["digest"])
        witness.expect("described", "leaves")
        reasons = "thinking" in known["capabilities"]
        disable = (
            controlled
            and reasons
            and self.provider.reasoning_can_be_disabled(model, CONTEXT_WINDOW)
        )
        repeats = (
            self.provider.repeats(model, CONTEXT_WINDOW, disable_thinking=disable)
            if controlled
            else None
        )
        if controlled:
            # Whether it reasons and whether it repeats have to be of this model too.
            witness.expect("asked", "has it")
        product = self.setting.product
        facts = {
            "product": {"id": product.id, **asdict(product.origin)},
            "model": known,
            "provider": {
                "name": "ollama",
                "version": self.version,
                "environment": dict(self.provider.environment),
                "simulated": self.provider.simulated,
            },
            "inference": {
                "controlled": controlled,
                "reasoningDisabled": disable,
                "contextWindowAsked": CONTEXT_WINDOW,
                # Whether the same seed gives the same answer. Nobody asked in the baseline.
                "repeats": repeats,
            },
            "machine": machine(PROGRAMS_OF_CASES),
            "evaluator": evaluator_sha256(),
        }
        name = str(Identity.of(facts))
        self.configurations[name] = Configuration(
            self._conditions(model),
            controlled,
            disable,
            self.facts.add(facts),
            digest=known["digest"],
        )
        return name

    # ---------- running ----------

    def phases(self, candidates: Candidates) -> Phases:
        return Phases(
            evaluation=self.evaluation,
            executions=self.workplace.executions,
            frozen=self.frozen,
            steps=tuple(self.steps),
            candidates=candidates,
            configuration=self.configuration,
            processor=self.facts.processor,
        )

    def refused(self, keys: Iterable[Key]) -> list[str]:
        """Why these executions may not begin, if any of them may not."""
        found = set()
        if not self.provider.simulated and not self.f0_passed:
            found.add("F0 has to pass before a real model, with this evaluator and these cases")
        for key in keys:
            step = self.steps.get(key.case)
            case = step.case if step else self.cases.get(key.case)
            if case is None:
                found.add(f"{key.case}: not a case of the evaluator")
            elif self.frozen.keeps(case) and key.set != LAST_PHASE and not self.provider.simulated:
                found.add(
                    "a reserved case, or a step of one, only runs with a real model in the last "
                    "phase"
                )
        return sorted(found)

    def run(self, keys: Iterable[Key]) -> Iterator[tuple[Key, Outcome]]:
        keys = list(keys)
        if refused := self.refused(keys):
            raise FrozenError("; ".join(refused))
        yield from self.workplace.run(keys, self._execute, self._exposure)

    def _exposure(self, key: Key) -> Exposure:
        """What the record says of an attempt before the model has anything of the case.

        The list has to be the one of now. A draw sees nobody at work in the folder of a session
        that is still opening, nor in one that it does not look at.
        """
        if Frozen.load(self.setting.frozen) != self.frozen:
            raise SessionError(
                "the list of the cases changed after this session read it: run the command again"
            )
        case = self.steps[key.case].case if key.case in self.steps else self.cases[key.case]
        facts = str(self.configurations[key.configuration].facts)
        return Exposure(facts, self.provider.simulated, case.id, case.asked_sha256)

    def _execute(self, key: Key, folder: Path) -> Outcome:
        """Whatever runs, and however it ends, somebody sees which model it was with."""
        self.inference.ready()
        starts, configuration = self.inference.starts, self.configurations[key.configuration]
        witness = Witness(self.provider, configuration.conditions.model, configuration.digest)
        trial = self._trial(key)

        def attempt() -> Outcome:
            try:
                return trial(key, folder, witness)
            except NotConfirmedError:
                return witness.not_shown()

        outcome = outcome_of(attempt, folder)
        with contextlib.suppress(OSError, ZoneError):
            # If it ended meanwhile it starts now, and not with the next execution: nobody else
            # can say which model has the name. A model without memory for it may end all of it.
            self.inference.ready()
        outcome = witness.confirm(outcome, restarted=self.inference.starts > starts)
        # In the session until now. More than one says that Ollama had to start again.
        starts_now = {"ollamaStarts": self.inference.starts}
        return dataclasses.replace(outcome, result={**outcome.result, **starts_now})

    def _trial(self, key: Key) -> Trial | StepTrial:
        if key.case in self.steps:
            return StepTrial(
                steps=self.steps,
                configurations=self.configurations,
                provider=self.provider,
                judge=self.judge,
                executions=self.workplace.executions,
                ollama=self.inference,
            )
        return Trial(
            cases=self.cases,
            configurations=self.configurations,
            provider=self.provider,
            judge=self.judge,
            executions=self.workplace.executions,
            ollama=self.inference,
        )

    # ---------- judging again ----------

    def judge_again(self, name: str, reason: str) -> list[Key]:
        """All the executions of a case, of every model, with the checks as they are now. The ones
        of a single step too, where the same checks decide.

        What each one left was kept for this. If one of them is not here any more, nothing is
        judged: a case has one judge.
        """
        case, executions = self.cases[name], self.workplace.executions
        steps = {step.id for step in self.steps.values() if step.case.id == name}
        found = [
            (key, attempt)
            for key, attempt in executions.all()
            if key.evaluation == self.evaluation
            and key.case in {name, *steps}
            and attempt.state == "concluded"
            and (attempt.end.get("judgement") or {}).get("case") not in (None, case.sha256)
        ]
        trees = {key: self.workplace.place(key, attempt.number) / "tree" for key, attempt in found}
        if lost := [str(key) for key, tree in trees.items() if not tree.is_dir()]:
            raise SessionError(f"what these executions left is not here: {', '.join(lost)}")
        for key, attempt in found:
            place = _unused(trees[key].parent / f"judgement-{case.sha256[:12]}")
            judged = self.judge.judge(case, trees[key], attempt.end["tree"], place)
            judgement: Mapping[str, Any] = published_judgement(judged)
            if key.case in steps:
                again = grade_change(attempt.end["grade"], judgement).verdict()
            else:
                again = verdict({**attempt.end, "judgement": judgement})
            executions.judge(key, attempt.number, reason, judgement=judgement, **again)
        return [key for key, _ in found]


def _unused(folder: Path) -> Path:
    """With a number, where there is one already: it is of a judgement that was cut, and what was
    written once is never replaced."""
    others = (folder.with_name(f"{folder.name}-{number}") for number in itertools.count(2))
    return next(place for place in itertools.chain([folder], others) if not place.exists())
