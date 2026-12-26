import dataclasses
import json
import os
import pwd
import secrets
from collections.abc import Callable, Iterator, Mapping
from contextlib import contextmanager
from pathlib import Path
from typing import Any

import pytest
from docgen_eval import __main__ as commands
from docgen_eval import zone as zones
from docgen_eval.calls import AGENT_SCHEMAS, sha256
from docgen_eval.case import TASKS, Case, load_all
from docgen_eval.cgroups import Limits
from docgen_eval.evaluation import Key, Outcome
from docgen_eval.execution import GIB, PROGRAMS_OF_CASES, Bounds, Conditions
from docgen_eval.fake_ollama import FakeAnswer, FakeModel, FakeOllama
from docgen_eval.product import IMAGE, Product
from docgen_eval.provider import Provider
from docgen_eval.publishing import CHECKOUT
from docgen_eval.relay import Relay, RelaySettings
from docgen_eval.steps import StepCase, load_steps
from docgen_eval.witness import Witness
from docgen_eval.zone import (
    HOME,
    PROGRAMS,
    TEMPORARY,
    WORK,
    Area,
    Bind,
    Machine,
    ZoneSpec,
    own_mounts,
)
from fastapi.testclient import TestClient

from docgen_ai import prompts as engine_prompts
from docgen_ai.api import create_app
from docgen_ai.operations import OperationRegistry
from docgen_ai.prompts import Prompt
from docgen_ai.providers.ollama import OllamaProvider

EXAMPLES = Path(__file__).resolve().parents[3] / "contracts" / "engine-api" / "v1" / "examples"
MODEL = "fake:1b"
ROUTES = {
    "planner": ("/v1/agents/planner/step", "planner-step-request"),
    "executor": ("/v1/agents/executor/step", "executor-step-request"),
    "reviewer": ("/v1/agents/reviewer/step", "reviewer-step-request"),
    "debugger": ("/v1/agents/debugger/step", "debugger-step-request"),
    "documenter": ("/v1/agents/documenter/step", "documenter-step-request"),
    "memory": ("/v1/agents/memory/notes", "memory-notes-request"),
}
PLAN = {
    "plan": {
        "summary": "One step.",
        "steps": [{"title": "Do it", "description": "Change the file.", "files": ["a.py"]}],
        "risks": [],
        "acceptance_criteria": ["It works."],
    }
}
CHANGE = {"change_set": {"summary": "Nothing to change.", "changes": []}}
ANSWERS: Mapping[str, Any] = {
    "planner": PLAN,
    "executor": CHANGE,
    "reviewer": {"review": {"summary": "Fine.", "findings": []}},
    "debugger": {"diagnosis": {"cause": "A typo.", "correction": None}},
    "documenter": CHANGE,
    "memory": {"notes": []},
}


CONFIRMED: Mapping[str, Any] = {
    "identity": {"state": "same", "expected": "a" * 64, "loaded": "a" * 64}
}
"""What the end of an execution says when somebody saw which model answered. A result without it
says nothing of a model."""


def pytest_configure(config: pytest.Config) -> None:
    config.addinivalue_line("markers", "zones: needs Linux namespaces, so it runs as root")
    config.addinivalue_line("markers", "product: runs the packaged DocGen (set by its fixture)")
    if os.geteuid() == 0:
        own_mounts()


def pytest_collection_modifyitems(items: list[pytest.Item]) -> None:
    for item in items:
        if "product" in getattr(item, "fixturenames", ()):
            item.add_marker("product")
    if os.geteuid() == 0:
        return
    # A test that is skipped where it matters would look like a test that passed.
    if os.environ.get("CI"):
        raise pytest.UsageError("the tests of the evaluator need root: run them with sudo")
    for item in items:
        if item.get_closest_marker("zones"):
            item.add_marker(pytest.mark.skip(reason="a zone needs root"))


@pytest.fixture(scope="session", autouse=True)
def personal_checkout() -> Iterator[None]:
    """The checkout is in the folder of somebody, as in most computers. No zone may need it."""
    owner = pwd.struct_passwd(("somebody", "x", 1000, 1000, "", str(CHECKOUT), "/bin/sh"))
    users = [*pwd.getpwall(), owner]
    with pytest.MonkeyPatch.context() as patch:
        patch.setattr(pwd, "getpwall", lambda: users)
        yield


def product_prompts() -> dict[str, str]:
    """The system prompts of the engine in this repository, hash to identifier."""
    return {
        sha256(value.system.encode()): value.id
        for value in vars(engine_prompts).values()
        if isinstance(value, Prompt)
    }


class Engine:
    """The real engine, in this process, asking its questions to ``url``."""

    def __init__(self, url: str) -> None:
        self._token = secrets.token_hex(32)
        self._client = TestClient(
            create_app(
                token=self._token,
                allowed_host="testserver",
                registry=OperationRegistry(),
                request_shutdown=lambda: None,
                provider=OllamaProvider(url),
            )
        )

    def ask(self, agent: str, **changes: Any) -> dict[str, Any]:
        """One step of the agent, with the example of the contract. Returns the last event."""
        route, example = ROUTES[agent]
        request = json.loads((EXAMPLES / f"{example}.json").read_text(encoding="utf-8"))
        request |= {"model": MODEL, **changes}
        response = self._client.post(
            route, json=request, headers={"Authorization": f"Bearer {self._token}"}
        )
        assert response.status_code == 200, response.text
        last: dict[str, Any] = json.loads(response.text.strip().splitlines()[-1])
        return last


def by_agent(request: Mapping[str, Any]) -> FakeAnswer:
    """A valid answer for every agent."""
    agent = AGENT_SCHEMAS[request["format"]["title"]][0]
    return FakeAnswer(text=json.dumps(ANSWERS[agent]))


class Starved:
    """An Ollama whose model the system ends, for lack of memory, whenever it is asked something.

    Ollama does not say why the model stopped. Only the limits of its zone do.
    """

    def __init__(self) -> None:
        self.kills = 0

    def __call__(self, _: Mapping[str, Any]) -> FakeAnswer:
        self.kills += 1
        return FakeAnswer(error="model runner has unexpectedly stopped", status=500)

    def processes(self) -> tuple[int, ...]:
        return ()

    def memory_kills(self) -> int:
        return self.kills


@pytest.fixture
def settings() -> RelaySettings:
    return RelaySettings(model=MODEL, prompts=product_prompts())


@contextmanager
def relayed(
    folder: Path,
    settings: RelaySettings,
    answers: Any = by_agent,
    relay_type: type[Relay] = Relay,
    **server: Any,
) -> Iterator[tuple[Engine, Relay, FakeOllama]]:
    """Engine, relay and scripted Ollama, connected by real sockets."""
    with (
        FakeOllama(answers, **server) as ollama,
        relay_type(settings, ("127.0.0.1", 0), ollama.address, folder) as relay,
    ):
        yield Engine(relay.url), relay, ollama


def watched(
    trial: Callable[[Key, Path, Witness], Outcome], provider: Provider, model: FakeModel
) -> Callable[[Key, Path], Outcome]:
    """A trial whose model somebody confirms, as a session does with whatever runs in it."""

    def execute(key: Key, folder: Path) -> Outcome:
        witness = Witness(provider, model.name, model.digest)
        return witness.confirm(trial(key, folder, witness))

    return execute


# ---------- zones ----------

# A user of its own for each run of the tests, so that two runs at the same time do not see each
# other's processes.
UID = 62000 + os.getpid() % 2000
MIB = 1024 * 1024
DISK = 16 * MIB
ENVIRONMENT = {
    "PATH": f"{PROGRAMS}:/usr/bin:/bin",
    "HOME": HOME,
    "TMPDIR": TEMPORARY,
    "LC_ALL": "C.UTF-8",
}


@pytest.fixture(scope="session")
def machine() -> Machine:
    return Machine.with_programs(["python3", "java", "node"])


@pytest.fixture
def area(tmp_path: Path) -> Iterator[Area]:
    with Area(tmp_path / "area", DISK) as area:
        for name in ("home", "temporary"):
            area.folder_for(name, UID)
        yield area


@pytest.fixture
def spec(machine: Machine, area: Area) -> ZoneSpec:
    return ZoneSpec(
        name=f"test-{os.getpid()}",
        uid=UID,
        limits=Limits(memory=192 * MIB, processes=40, cpus=2),
        environment=ENVIRONMENT,
        binds=(*machine.binds, Bind(area.folder, WORK, writable=True)),
        links={**machine.links, "/tmp": TEMPORARY},  # noqa: S108 - the zone's own
    )


@pytest.fixture
def change_init(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> Callable[[str, str], None]:
    """Starts the zones of a test with another version of their first process."""

    def change(original: str, other: str) -> None:
        source = zones.INIT.read_text()
        assert source.count(original) == 1, "the first process changed: update this test"
        program = tmp_path / "zone_init.py"
        program.write_text(source.replace(original, other))
        monkeypatch.setattr(zones, "INIT", program)

    return change


# ---------- the whole product ----------

OTHER_MODEL = "other:2b"
# Another range of users than the one of the zones above.
PRODUCT_UID = 64000 + os.getpid() % 1000


@pytest.fixture(scope="session")
def product(tmp_path_factory: pytest.TempPathFactory) -> Product:
    """The package that ``package.sh`` left in this checkout."""
    if not (CHECKOUT / IMAGE).is_dir():
        if os.environ.get("CI"):
            pytest.fail("there is no package of DocGen in this checkout")
        pytest.skip("needs the package: infrastructure/packaging/desktop/package.sh")
    return Product.add(tmp_path_factory.mktemp("products"), CHECKOUT)


@pytest.fixture(scope="session")
def validation() -> Case:
    return Case.load(TASKS / "py-validation")


@pytest.fixture(scope="session")
def conditions(product: Product) -> Callable[..., Conditions]:
    machine = Machine.with_programs(PROGRAMS_OF_CASES)
    bounds = Bounds(zone=Limits(memory=3 * GIB, processes=512, cpus=4), disk=512 * MIB)

    def make(ollama: FakeOllama, model: str = MODEL, **options: Any) -> Conditions:
        return Conditions(
            product=product,
            model=model,
            ollama=ollama.address,
            machine=machine,
            **{"uid": PRODUCT_UID, "bounds": bounds, **options},
        )

    return make


def two_models(answers: Any = by_agent) -> FakeOllama:
    """It outlives the executions, as the real one does."""
    return FakeOllama(answers, (FakeModel(MODEL), FakeModel(OTHER_MODEL, digest="e" * 64)))


# ---------- the commands, without a zone ----------

type Run = Callable[..., tuple[int, str, str]]


@pytest.fixture
def folder(tmp_path: Path) -> Path:
    return tmp_path / "eval"


@pytest.fixture
def run(folder: Path, monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]) -> Run:
    """The command line, without the zones. Returns its status and what it said."""
    monkeypatch.setattr(commands.os, "geteuid", lambda: 0)
    monkeypatch.setattr(commands, "own_mounts", lambda: None)
    # Who draws looks there too, and this computer may have results of its own.
    monkeypatch.setattr(commands, "FOLDER", folder.with_name("usual"))

    def run(*arguments: str) -> tuple[int, str, str]:
        status = commands.main(["--folder", str(folder), *arguments])
        said = capsys.readouterr()
        return status, said.out, said.err

    return run


@pytest.fixture
def frozen(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> Path:
    """The list of the repository, where the commands may change it."""
    frozen = tmp_path / "frozen.json"
    frozen.write_bytes(commands.FROZEN.read_bytes())
    monkeypatch.setattr(commands, "FROZEN", frozen)
    monkeypatch.setattr(commands, "RESULTS", tmp_path / "results")
    return frozen


def made_again(monkeypatch: pytest.MonkeyPatch) -> dict[str, StepCase]:
    """The same steps, as if somebody had made them of a repository that nobody draws."""
    steps = load_steps(load_all())
    material = steps["documenter-py-timeout"].case
    steps = {name: dataclasses.replace(step, case=material) for name, step in steps.items()}
    monkeypatch.setattr(commands, "load_steps", lambda *_: steps)
    return steps
