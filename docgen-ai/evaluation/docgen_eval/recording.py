"""Records what DocGen asks of its agents, with the simulated provider (plan, section 4).

The requests are the ones that the Java application really sends, so they go on being valid when a
prompt changes. It is done once, by a person, and what it gives is part of the cases.
"""

import dataclasses
import json
import sys
import sysconfig
from collections.abc import Callable, Iterable, Mapping
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Self

from docgen_eval.approvals import Approver
from docgen_eval.calls import given
from docgen_eval.case import Case, copy_into
from docgen_eval.cgroups import Limits
from docgen_eval.execution import GIB, PROGRAMS_OF_CASES, Bounds, Conditions, Stage
from docgen_eval.fake_ollama import FakeModel, FakeOllama
from docgen_eval.product import Product
from docgen_eval.simulated import NOTHING, Solver, between
from docgen_eval.steps import NEW_EVERY_TIME, STANDS_FOR, StepCase
from docgen_eval.zone import WORK, Bind, Machine, ZoneSpec, copy_for_a_zone, is_personal

RECORDER = "/recorder"
RECORDED = "recorded"
PYTHON = "bin/python{}.{}".format(*sys.version_info)


@dataclass(frozen=True)
class Asked:
    agent: str
    body: Mapping[str, Any]


class RecordingStage(Stage):
    """A stage where the engine writes down what it is asked."""

    def __init__(self, case: Case, conditions: Conditions, folder: Path, engine: "Engine") -> None:
        super().__init__(case, conditions, folder)
        self._engine = engine

    def _spec(self, place: Path) -> ZoneSpec:
        spec = super()._spec(place)
        self.area.folder_for(RECORDED, self.conditions.uid)
        recorder = copy_for_a_zone(Path(__file__).with_name("recorder.py"), place)
        command = [
            *(f"{RECORDER}/python/{PYTHON}", "-I", f"{RECORDER}/recorder.py"),
            *(f"{RECORDER}/sources", f"{RECORDER}/packages", f"{WORK}/{RECORDED}"),
        ]
        return dataclasses.replace(
            spec,
            environment={**spec.environment, "DOCGEN_ENGINE_COMMAND": ",".join(command)},
            binds=(
                *spec.binds,
                Bind(recorder, f"{RECORDER}/recorder.py"),
                Bind(self._engine.sources, f"{RECORDER}/sources"),
                Bind(self._engine.packages, f"{RECORDER}/packages"),
                Bind(self._engine.python, f"{RECORDER}/python"),
            ),
        )

    def asked(self) -> list[Asked]:
        """Everything the agents were asked until now, in order."""
        files = sorted((self.area.folder / RECORDED).iterdir())
        return [Asked(file.name.split(".")[1], json.loads(file.read_bytes())) for file in files]


@dataclass(frozen=True)
class Engine:
    """The engine of the product, as source code."""

    sources: Path
    packages: Path
    """Where its dependencies are installed."""
    python: Path
    """The Python they were installed for. The one of the machine may be of another version."""

    @classmethod
    def of(cls, checkout: Path, folder: Path) -> Self:
        """Copies the engine of a checkout, because no zone sees a personal folder."""
        python = Path(sys.base_prefix)
        engine = cls(
            folder / "sources",
            folder / "packages",
            # One that is there for everybody shares its folder with much more, as in /usr.
            folder / "python" if is_personal(python) else python,
        )
        for source, copy in (
            (checkout / "docgen-ai/src", engine.sources),
            (Path(sysconfig.get_path("purelib")), engine.packages),
            (python, engine.python),
        ):
            if copy != source:
                copy.mkdir(parents=True)
                copy_into(source, copy)
        return engine


class RecordingError(Exception):
    """The task did not go as the case expects, so what was asked does not serve."""


def record(case: Case, conditions: Conditions, engine: Engine, folder: Path) -> list[Asked]:
    """The task of a case from the request to the end, and all that its agents were asked."""
    with RecordingStage(case, conditions, folder, engine) as stage:
        stage.set_up()
        course = Approver(stage).run()
        if course.task.get("state") != "COMPLETED":
            why = (course.task.get("failure") or {}).get("code") or course.ended
            raise RecordingError(f"{case.id}: the task did not complete: {why}")
        return stage.asked()


# ---------- the cases of one step ----------


class Tried(Solver):
    """Answers a task so that DocGen asks for the steps of a case, with the files they need."""

    def __init__(self, step: StepCase) -> None:
        case, broken = step.case, step.folder / "broken"
        self._correction: Mapping[str, Any] = NOTHING
        if step.applied == "broken":
            proposed = {**STANDS_FOR, "files": [step.expected["path"]]}
            super().__init__(
                case,
                change=between(case.folder / "repository", broken, case.deleted("reference")),
                debugger={"diagnosis": {"cause": "A cause.", "correction": proposed}},
            )
            self._correction = between(broken, case.folder / "reference")
        else:
            super().__init__(case, "wrong" if step.applied == "wrong" else "reference")
        if not self.files:
            # Nothing has to change, and the agents need to see the file to know it.
            wrong = case.folder / "wrong"
            self.files = [str(p.relative_to(wrong)) for p in wrong.rglob("*") if p.is_file()]
            self.reads = self.files

    def answer(self, agent: str, last_step: bool, request: Mapping[str, Any]) -> Any:
        if agent == "executor" and STANDS_FOR["title"] in given(request):
            return {"change_set": self._correction}
        return super().answer(agent, last_step, request)


def record_steps(
    steps: Iterable[StepCase],
    product: Product,
    engine: Engine,
    folder: Path,
    at_a_time: int = 3,
    watch: Callable[[str], None] = lambda _: None,
) -> None:
    """Writes ``request.json`` in the folder of each step, and ``correction.json``."""
    tasks: dict[tuple[str, str], list[StepCase]] = {}
    for step in steps:
        # The planner and the executor come before any change, in the task with the reference.
        applied = step.id if step.applied == "broken" else step.applied or "reference"
        tasks.setdefault((step.case.id, applied), []).append(step)
    machine = Machine.with_programs(PROGRAMS_OF_CASES)

    def one(number: int, wanted: list[StepCase]) -> None:
        model = FakeModel("fake:1b")
        with FakeOllama(Tried(wanted[0]), (model,)) as ollama:
            conditions = Conditions(
                product=product,
                model=model.name,
                ollama=ollama.address,
                machine=machine,
                uid=62_000 + number,
                bounds=Bounds(zone=Limits(3 * GIB, processes=512, cpus=4), disk=GIB // 2),
            )
            asked = record(wanted[0].case, conditions, engine, folder / str(number))
        for step in wanted:
            for name, body in chosen(step, asked).items():
                text = json.dumps(body, ensure_ascii=False, indent=2)
                (step.folder / f"{name}.json").write_text(f"{text}\n", encoding="utf-8")
            watch(step.id)

    with ThreadPoolExecutor(at_a_time) as pool:
        for done in [pool.submit(one, *task) for task in enumerate(tasks.values())]:
            done.result()


def chosen(step: StepCase, asked: list[Asked]) -> dict[str, dict[str, Any]]:
    """The last request of the agent is the one with every file that it needs."""
    of = {agent: [a.body for a in asked if a.agent == agent] for agent in (step.agent, "executor")}
    if not of[step.agent]:
        raise RecordingError(f"{step.id}: DocGen did not ask the {step.agent}")
    found = {"request": of[step.agent][-1]}
    if step.agent == "debugger":
        found["correction"] = of["executor"][-1]
        text = json.dumps(found["correction"])
        if any(words not in text for words in STANDS_FOR.values()):
            raise RecordingError(f"{step.id}: DocGen did not send the correction to the executor")
    return {
        name: {field: body[field] for field in body if field not in NEW_EVERY_TIME}
        for name, body in found.items()
    }
