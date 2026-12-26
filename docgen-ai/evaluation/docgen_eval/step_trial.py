"""One step of one agent, from the recorded request to the grade (plan, sections 4 and 8.3)."""

import json
from collections.abc import Mapping
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any

from docgen_eval import answers, grading, relay
from docgen_eval.answers import Step, may_touch
from docgen_eval.calls import execution_seed
from docgen_eval.engine import EngineRoom
from docgen_eval.evaluation import NOT_SHOWN, Executions, Key, Outcome
from docgen_eval.execute import (
    Configuration,
    by_hardware,
    failures,
    out_of_memory,
    published_call,
    published_judgement,
)
from docgen_eval.execution import CONTEXT_WINDOW, first_request_problems
from docgen_eval.grading import Grade
from docgen_eval.journal import write_private
from docgen_eval.judge import Judge
from docgen_eval.manifest import scan, tree_sha256
from docgen_eval.measures import Ollama, Sampler, times
from docgen_eval.proposal import RefusedError, apply
from docgen_eval.provider import OUT_OF_MEMORY, NotLoadedError, Provider
from docgen_eval.relay import CHAT, Control
from docgen_eval.steps import STANDS_FOR, StepCase
from docgen_eval.witness import Witness

STEP_SECONDS = 15 * 60.0
"""What a model has for a step. The plan counts on 34 seconds to 3.5 minutes (section 11.1)."""


@dataclass(frozen=True)
class StepTrial:
    steps: Mapping[str, StepCase]
    configurations: Mapping[str, Configuration]
    provider: Provider
    judge: Judge
    executions: Executions
    ollama: Ollama | None = None
    seconds: float = STEP_SECONDS

    def __call__(self, key: Key, folder: Path, witness: Witness) -> Outcome:
        step, configuration = self.steps[key.case], self.configurations[key.configuration]
        conditions, control = configuration.conditions, None
        if configuration.controlled:
            seed = execution_seed(key.evaluation, key.case, key.repetition)
            control = Control(seed, configuration.disable_thinking)
        about: dict[str, Any] = {
            **{"product": conditions.product.id, "facts": configuration.facts},
            **{"step": step.sha256, "source": step.case.id, "agent": step.agent},
        }
        with EngineRoom(conditions, folder, control, step.case.secrets) as room:
            try:
                loaded = witness.load(CONTEXT_WINDOW)
            except NotLoadedError as error:
                return by_hardware(self.executions, key, str(error), {**about, **NOT_SHOWN})
            room.relay.answered = witness.answered
            with Sampler(room.zone.processes, self.ollama) as sampler:
                said = [room.ask(step.agent, step.request(), self.seconds)]
                if step.agent == "debugger" and (correction := _correction(step, said[0])):
                    said.append(room.ask("executor", correction, self.seconds))
            window = self.provider.window(conditions.model)
            room.close()

        records = [call for call in room.relay.records if call.route == CHAT]
        first = records[0] if records else None
        if first is not None:
            about["firstRequest"] = first.comparable_sha256
        earlier = self.executions.first_request(key.evaluation, key.case, conditions.product.id)
        found = answers.steps(records, folder / "calls" / "bodies")
        if wrong := [
            *relay.problems(room.relay.records, controls=configuration.controlled),
            *first_request_problems(first, earlier),
            *_disagreements(found, said),
        ]:
            return Outcome("invalid", tuple(wrong), about)
        starved = bool(sampler.ollama_kills)
        if broken := failures(records, starved):
            return Outcome("interrupted", broken, about)
        if out_of_memory(records, starved):
            return by_hardware(self.executions, key, OUT_OF_MEMORY, about, "finished")
        grade, ended = self._grade(step, found, folder), "finished" if said[-1] else "time"
        if grade.judgement:
            about |= {"tree": tree_sha256(scan(folder / "tree")), "judgement": grade.judgement}
        result = {
            **about,
            "ended": ended,
            "error": [event["error"]["code"] for event in said if event.get("type") == "error"],
            "answers": {"agents": answers.counts(found)},
            **grade.verdict(ended),
            "leaked": sorted({name for call in records for name in call.secrets_seen}),
            "calls": [published_call(call) for call in records],
            "seconds": times(records, (), room.seconds),
            "load": asdict(loaded),
            "window": window,
            "memory": {
                **sampler.peaks(),
                "zone": room.zone.usage.peak_memory,
                "ollamaKills": sampler.ollama_kills,
            },
        }
        return Outcome("concluded", (), result)

    # ---------- what each agent has to get right ----------

    def _grade(self, step: StepCase, found: list[Step], folder: Path) -> Grade:
        answered = found[0] if found else None
        if answered is None or answered.answer is None:
            return Grade(False, {"answer": "none"})
        if step.agent == "memory":
            notes = answered.answer.get("notes") or []
            write_private(folder / "notes.json", json.dumps(notes, indent=2).encode())
            return grading.grade_notes(notes)
        outcome = answered.outcome
        if outcome is None:
            # The files it needs are in the request.
            return Grade(False, {"answer": "tools"})
        if step.agent == "planner":
            start = scan(step.case.folder / "repository")
            return grading.grade_plan(step, start, answered.request, outcome)
        if step.agent == "reviewer":
            return grading.grade_review(step, outcome)
        if step.agent == "debugger":
            return self._grade_correction(step, outcome, found[1:], folder)
        return self._grade_change(step, outcome, folder)

    def _grade_change(self, step: StepCase, change: Mapping[str, Any], folder: Path) -> Grade:
        """Of the executor, by the hidden checks of the case. Of the documenter, by the text."""
        case, tree = step.case, folder / "tree"
        step.write(tree)
        start = scan(tree)
        try:
            done = apply(change, tree)
        except RefusedError as refused:
            return Grade(False, {"refused": refused.reason})
        outside = sum(not may_touch(case, start, *file) for file in done)
        if step.agent == "documenter":
            return grading.grade_documentation(step, done, tree)
        return self._judged(step, {"files": len(done), "outside": outside}, folder)

    def _grade_correction(
        self, step: StepCase, diagnosis: Mapping[str, Any], then: list[Step], folder: Path
    ) -> Grade:
        """The cause, and whether the tests pass when the same model applies its correction."""
        cause = grading.grade_cause(step, diagnosis)
        about: dict[str, Any] = {"cause": dict(cause.about), "causeRight": cause.right}
        applied = next((s.outcome for s in then if s.agent == "executor"), None)
        if applied is None:
            return Grade(False, {**about, "passes": False, "correction": "not applied"})
        tree = folder / "tree"
        step.write(tree)
        try:
            apply(applied, tree)
        except RefusedError as refused:
            return Grade(False, {**about, "passes": False, "refused": refused.reason})
        return self._judged(step, about, folder)

    def _judged(self, step: StepCase, about: Mapping[str, Any], folder: Path) -> Grade:
        tree = folder / "tree"
        judged = self.judge.judge(step.case, tree, tree_sha256(scan(tree)), folder / "judgement")
        return grading.grade_change(about, published_judgement(judged))


def _correction(step: StepCase, said: Mapping[str, Any]) -> dict[str, Any] | None:
    """The request of DocGen to correct, with the words of this diagnosis in their place.

    It was recorded with the file that has the mistake. With another one the request would not be
    what DocGen sends, and the correction would not solve it either, so nobody is asked.
    """
    proposed = ((said.get("payload") or {}).get("diagnosis") or {}).get("correction")
    files = map(answers.clean_path, (proposed or {}).get("files") or ())
    if not proposed or step.expected["path"] not in files:
        return None
    text = json.dumps(step.request("correction"))
    for name, words in STANDS_FOR.items():
        text = text.replace(json.dumps(words)[1:-1], json.dumps(proposed[name])[1:-1])
    request: dict[str, Any] = json.loads(text)
    return request


def _disagreements(found: list[Step], said: list[Mapping[str, Any]]) -> list[str]:
    """Whether the engine took an answer has to be the same for the engine and for who counts."""
    pairs = zip(found, said, strict=False)
    if any(event and (step.answer is None) == (event["type"] == "result") for step, event in pairs):
        return ["the engine and the evaluator do not agree on whether an answer is valid"]
    return []
