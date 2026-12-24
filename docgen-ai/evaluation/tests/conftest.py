import json
import os
import secrets
from collections.abc import Iterator, Mapping
from contextlib import contextmanager
from pathlib import Path
from typing import Any

import pytest
from docgen_eval.calls import AGENT_SCHEMAS, sha256
from docgen_eval.cgroups import Limits
from docgen_eval.fake_ollama import FakeAnswer, FakeOllama
from docgen_eval.relay import Relay, RelaySettings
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


def pytest_configure(config: pytest.Config) -> None:
    config.addinivalue_line("markers", "zones: needs Linux namespaces, so it runs as root")
    if os.geteuid() == 0:
        own_mounts()


def pytest_collection_modifyitems(items: list[pytest.Item]) -> None:
    if os.geteuid() == 0:
        return
    # A test that is skipped where it matters would look like a test that passed.
    if os.environ.get("CI"):
        raise pytest.UsageError("the tests of the evaluator need root: run them with sudo")
    for item in items:
        if item.get_closest_marker("zones"):
            item.add_marker(pytest.mark.skip(reason="a zone needs root"))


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
