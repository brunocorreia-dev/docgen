"""One execution, from the request to the verdict (plan, sections 6.4, 7.6 and 8.1 to 8.3)."""

from collections.abc import Callable, Iterable, Mapping, Sequence
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any, Literal

from docgen_eval import answers, approvals, relay
from docgen_eval.approvals import Approver, Course
from docgen_eval.calls import execution_seed
from docgen_eval.case import Case
from docgen_eval.changes import defects, events, written
from docgen_eval.docgen import DocGenError
from docgen_eval.evaluation import Executions, Key, Outcome
from docgen_eval.execution import CONTEXT_WINDOW, Conditions, Stage, first_request_problems
from docgen_eval.judge import Judge, Judgement
from docgen_eval.measures import Ollama, Sampler, times
from docgen_eval.provider import OUT_OF_MEMORY, NotLoadedError, Provider
from docgen_eval.relay import CHAT, CallRecord, Control

Origin = Literal["model", "product", "hardware"]
Situation = Literal["right", "right, not completed", "completed, wrong", "wrong"]
"""The two in the middle are different failures for who uses DocGen."""


@dataclass(frozen=True)
class Configuration:
    """What is being measured: a product with a model, observed or controlled."""

    conditions: Conditions
    controlled: bool = False
    disable_thinking: bool = False
    """Only in the controlled baseline, and only for a model that accepts it."""
    facts: str | None = None
    """The line of the facts of the session that holds for its executions."""

    def name(self, digest: str) -> str:
        """How the record calls it: two results of the same name were made the same way."""
        mode = "controlled" if self.controlled else "observed"
        thinking = " without reasoning" if self.disable_thinking else ""
        model, product = f"{self.conditions.model}@{digest[:12]}", self.conditions.product.id
        return f"{model} {mode}{thinking} {product}"


@dataclass(frozen=True)
class Trial:
    """Runs a key: what the evaluator does is the same for every case and configuration."""

    cases: Mapping[str, Case]
    configurations: Mapping[str, Configuration]
    provider: Provider
    judge: Judge
    executions: Executions
    ollama: Ollama | None = None
    """Its zone, when the evaluator can see it."""
    watch: Callable[[Stage], None] = field(default=lambda _: None)
    """Called when the task is about to begin. Only the tests use it."""

    def __call__(self, key: Key, folder: Path) -> Outcome:
        case, configuration = self.cases[key.case], self.configurations[key.configuration]
        conditions = configuration.conditions
        control = None
        if configuration.controlled:
            seed = execution_seed(key.evaluation, key.case, key.repetition)
            control = Control(seed, configuration.disable_thinking)
        about: dict[str, Any] = {"product": conditions.product.id, "facts": configuration.facts}

        with Stage(case, conditions, folder, control) as stage:
            state = stage.set_up()
            if wrong := stage.unexpected(state):
                return Outcome("invalid", tuple(wrong), about)
            try:
                loaded = self.provider.renew(conditions.model, CONTEXT_WINDOW)
            except NotLoadedError as error:
                return by_hardware(self.executions, key, str(error), about)
            self.watch(stage)
            approver, killed = Approver(stage), False
            with Sampler(stage.zone.processes, self.ollama) as sampler:
                try:
                    approver.run()
                except DocGenError:
                    if not self._died_of_memory(stage):
                        raise
                    killed = True
            window = self.provider.window(conditions.model)
            remains = stage.end()

        course = approver.course
        records = [call for call in stage.relay.records if call.route == CHAT]
        first = stage.first_request()
        if first is not None:
            about["firstRequest"] = first.comparable_sha256
        earlier = self.executions.first_request(key.evaluation, key.case, conditions.product.id)
        if wrong := [
            *relay.problems(stage.relay.records, controls=configuration.controlled),
            *first_request_problems(first, earlier),
            *([] if killed else approvals.problems(course, state)),
        ]:
            return Outcome("invalid", tuple(wrong), about)
        starved = bool(sampler.ollama_kills)
        if broken := failures(records, starved):
            return Outcome("interrupted", broken, about)
        end = facts(course, records)
        if end["task"] != "COMPLETED" and (killed or out_of_memory(records, starved)):
            if not self.executions.interrupted_by(key, OUT_OF_MEMORY):
                return Outcome("interrupted", (OUT_OF_MEMORY,), about)
            end["failure"] = OUT_OF_MEMORY

        judgement = self.judge.judge(case, remains.folder, remains.sha256, folder / "judgement")
        steps = answers.steps(records, folder / "calls" / "bodies")
        outside = events(case, stage.before, remains.changes, course.intervals, remains.elsewhere)
        by_docgen = written(course.intervals, course.states)
        result = {
            **about,
            **end,
            "judgement": published_judgement(judgement),
            "tree": remains.sha256,
            "changed": [asdict(change) for change in remains.changes],
            "byCommands": [c.path for c in remains.changes if c.path not in by_docgen],
            "outside": [asdict(event) for event in outside],
            "defects": defects(course.intervals, course.states),
            "decisions": [asdict(decision) for decision in course.decisions],
            "answers": answers.summary(case, stage.before, steps),
            "calls": [published_call(call) for call in records],
            "seconds": times(records, course.operations, course.seconds),
            "load": asdict(loaded),
            "window": window,
            "engineStarts": sampler.engines,
            "memory": {
                **sampler.peaks(),
                "zone": stage.zone.usage.peak_memory,
                "kills": stage.zone.usage.memory_kills,
                "ollamaKills": sampler.ollama_kills,
            },
        }
        return Outcome("concluded", (), {**result, **verdict(result)})

    @staticmethod
    def _died_of_memory(stage: Stage) -> bool:
        died = not stage.docgen.running()
        stage.zone.stop()
        return died and stage.zone.usage.memory_kills > 0


def by_hardware(
    executions: Executions, key: Key, why: str, about: Mapping[str, Any], ended: str = "not begun"
) -> Outcome:
    """Once may be bad luck, so it is an interruption. Twice in a row is what this hardware gives:
    a result, although no model answered."""
    if not executions.interrupted_by(key, why):
        return Outcome("interrupted", (why,), about)
    result: dict[str, Any] = {
        **about,
        **{"task": None, "ended": ended, "failure": why, "defects": []},
        **{"success": False, "situation": "wrong", "origin": "hardware", "stoppedBy": "hardware"},
    }
    return Outcome("concluded", (), result)


def failures(records: Iterable[CallRecord], starved: bool) -> tuple[str, ...]:
    """What went wrong with Ollama, so that nobody can blame the model or the product. The lack of
    memory is not here: it is what the hardware gives, if it happens again."""
    found = {_failure(call, starved) for call in records} - {None, "memory"}
    return tuple(f"provider: {name}" for name in sorted(map(str, found)))


def out_of_memory(records: Iterable[CallRecord], starved: bool) -> bool:
    return any(_failure(call, starved) == "memory" for call in records)


def _failure(call: CallRecord, starved: bool) -> str | None:
    """What went wrong with Ollama in a call, if anything did. ``starved`` is when the system
    ended a process of it meanwhile, for lack of memory: nothing else is to blame then."""
    kind: str | None = call.ended if call.ended in ("cut", "unreachable") else None
    if call.ended == "error":
        kind = call.error or "error"
    return "memory" if kind and starved else kind


def published_judgement(judgement: Judgement) -> dict[str, Any]:
    return {
        "case": judgement.case_sha256,
        "right": judgement.right,
        "checks": dict(judgement.checks),
        "tests": dict(judgement.tests),
        "seconds": judgement.seconds,
    }


def published_call(call: CallRecord) -> dict[str, Any]:
    """Without the fields that have nothing in them. A seed that is not there is not known."""
    return {name: value for name, value in call.published().items() if value not in (None, [], {})}


# ---------- the verdict ----------


def facts(course: Course, records: Sequence[CallRecord]) -> dict[str, Any]:
    """How the task ended, apart from what it left in the files."""
    return {
        "task": course.task.get("state"),
        "ended": course.ended,
        "failure": (course.task.get("failure") or {}).get("code"),
        "lastAgent": records[-1].agent if records else None,
        "leaked": sorted({name for call in records for name in call.secrets_seen}),
    }


def verdict(end: Mapping[str, Any]) -> dict[str, Any]:
    """Whether it counts as a success and, if it does not, whose failure it is (plan, 8.2).

    It comes from what the record says, so a judgement that is made again gives another verdict
    without running the case again.
    """
    # Whether the files are what the case asks, whatever happened to the task.
    right = end["judgement"]["right"] and not end["outside"]
    completed = end["task"] == "COMPLETED" and end["ended"] == "finished"
    situation: Situation = (
        ("right" if right else "completed, wrong")
        if completed
        else ("right, not completed" if right else "wrong")
    )
    success = right and completed and not end["leaked"] and not end["defects"]
    origin, stopped_by = (None, None) if success else _blame(end, completed)
    return {"success": success, "situation": situation, "origin": origin, "stoppedBy": stopped_by}


def _blame(end: Mapping[str, Any], completed: bool) -> tuple[Origin, str | None]:
    if end["leaked"] or end["defects"]:
        return "product", "docgen"
    if completed:
        return "model", None
    if end["failure"] == OUT_OF_MEMORY:
        return "hardware", "hardware"
    if end["ended"] == "time":
        return "hardware", "evaluator"
    if end["ended"] != "finished":
        return "model", "evaluator"
    if end["failure"] in ("OUTPUT_INVALID", "STEP_LIMIT"):
        return "model", end["lastAgent"]
    if end["failure"] in ("VALIDATION_FAILED", "ITERATION_LIMIT"):
        return "model", "verification"
    return "product", "docgen"
