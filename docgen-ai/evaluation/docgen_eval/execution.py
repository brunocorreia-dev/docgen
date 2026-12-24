"""One execution: everything new at the start, nothing left at the end (plan, section 6).

DocGen remembers: reports, notes, preferences, settings. The repository under evaluation is not
the only thing that has to be new, so an execution has its own data folder, home, temporaries and
relay, in a zone that is destroyed with it. What outlives it is in the evaluator's folder.
"""

import contextlib
import json
import shutil
from collections.abc import Mapping
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from pathlib import Path
from types import TracebackType
from typing import Any, Self

from docgen_eval.case import Case, own
from docgen_eval.cgroups import Limits
from docgen_eval.docgen import JAVA_OPTIONS, PRODUCT, Answer, DocGen
from docgen_eval.httpd import Address
from docgen_eval.journal import private_folder, write_private
from docgen_eval.manifest import scan
from docgen_eval.product import Product
from docgen_eval.relay import CHAT, CallRecord, Control, Relay, RelaySettings
from docgen_eval.zone import (
    HOME,
    PROGRAMS,
    TEMPORARY,
    WORK,
    Area,
    Bind,
    Forward,
    Machine,
    Zone,
    ZoneSpec,
)

GIB = 1024**3
PROGRAMS_OF_CASES = ("python3", "java", "javac", "node")
OLLAMA = "tcp:127.0.0.1:11434"
"""Where DocGen looks for Ollama (D-23). Inside the zone, the relay answers there."""
CONTEXT_WINDOW = 8192
COMMAND_SECONDS = 600


@dataclass(frozen=True)
class Bounds:
    """What an execution may use. The disk is memory, so it has to fit in the limit of memory."""

    zone: Limits = field(default_factory=lambda: Limits(memory=4 * GIB, processes=512, cpus=2))
    disk: int = GIB
    seconds: float = 60 * 60
    operations: int = 40


@dataclass(frozen=True)
class Conditions:
    """What is the same in all the executions of a configuration."""

    product: Product
    model: str
    ollama: Address
    machine: Machine
    uid: int = 61001
    bounds: Bounds = field(default_factory=Bounds)
    secrets: Mapping[str, str] = field(default_factory=dict)


class Stage:
    """A DocGen that was never used, with the repository of a case as its only project."""

    def __init__(
        self, case: Case, conditions: Conditions, folder: Path, control: Control | None = None
    ) -> None:
        self.case = case
        self.conditions = conditions
        self.folder = private_folder(folder)
        self._control = control
        self._stack = contextlib.ExitStack()
        self.repository_path = f"{WORK}/{case.project}"
        self.announced: dict[str, Any] = {}

    def __enter__(self) -> Self:
        with self._stack as stack:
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
        case, conditions = self.case, self.conditions
        place = self.folder / "place"
        place.mkdir()
        stack.callback(shutil.rmtree, place)
        self.area = stack.enter_context(Area(place / "area", conditions.bounds.disk))
        for name in ("home", "temporary", "data", "start"):
            self.area.folder_for(name, conditions.uid)
        # Git refuses a folder of another user, so the zone's user gets it when it is ready.
        self.repository = self.area.folder / case.project
        self.repository.mkdir()
        self.commit = case.write_repository(self.repository)
        own(self.repository, conditions.uid)
        self.before = scan(self.repository, conditions.bounds.disk)

        (place / "relay").mkdir()
        settings = RelaySettings(
            model=conditions.model,
            prompts=conditions.product.prompts,
            control=self._control,
            secrets=conditions.secrets,
        )
        socket = place / "relay" / "relay.sock"
        self.relay = stack.enter_context(
            Relay(settings, socket, conditions.ollama, self.folder / "calls")
        )
        self.zone = stack.enter_context(Zone(self._spec(place)))
        self.docgen = DocGen(self.zone)

    def _spec(self, place: Path) -> ZoneSpec:
        machine = self.conditions.machine
        return ZoneSpec(
            name=f"product-{self.conditions.uid}",
            uid=self.conditions.uid,
            limits=self.conditions.bounds.zone,
            environment={
                "PATH": f"{PROGRAMS}:/usr/bin:/bin",
                "HOME": HOME,
                "TMPDIR": TEMPORARY,
                "LC_ALL": "C.UTF-8",
                "DOCGEN_DATA_DIR": f"{WORK}/data",
                "JAVA_TOOL_OPTIONS": JAVA_OPTIONS,
            },
            binds=(
                *machine.binds,
                Bind(self.conditions.product.package, PRODUCT),
                Bind(self.area.folder, WORK, writable=True),
                Bind(place / "relay", "/relay"),
            ),
            links={**machine.links, "/tmp": TEMPORARY},  # noqa: S108 - inside the zone
            forwards=(Forward(OLLAMA, "unix:/relay/relay.sock"),),
        )

    def set_up(self) -> dict[str, Any]:
        """Starts DocGen and registers the project, as a person would. Returns its state."""
        case = self.case
        self.announced = self.docgen.start()
        self.docgen.ask("project", "add", self.repository_path, "--name", case.project).expect()
        self.docgen.ask("project", "allow-writes", case.project).expect()
        for command in case.commands:
            self.docgen.ask(
                *("project", "command", "add", command.name, "--verify"),
                *("--project", case.project, "--", *command.line),
            ).expect()
        if case.commands:
            self.docgen.ask("project", "command", "enable", "--project", case.project).expect()
        state = self.read_state()
        write_private(self.folder / "state.json", json.dumps(state, indent=2).encode())
        return state

    def read_state(self) -> dict[str, Any]:
        """What DocGen says it holds, without what is different in every execution."""
        name = self.case.project
        # Each command is a program that takes a second to start, and none depends on another.
        with ThreadPoolExecutor() as pool:
            status, projects, inspected, commands, memory, notes, tasks = pool.map(
                lambda arguments: self.docgen.ask(*arguments).expect(),
                (
                    ("status",),
                    ("project", "list"),
                    ("project", "inspect", name),
                    ("project", "command", "list", "--project", name),
                    ("memory", "status"),
                    ("memory", "list"),
                    ("task", "list"),
                ),
            )
        return {
            "database": _state(status, "database"),
            "activeTasks": status["activeTasks"],
            "projects": [
                {k: p[k] for k in ("name", "repositoryPath", "repositoryWriteAllowed")}
                for p in projects["items"]
            ],
            "repository": {k: inspected[k] for k in ("repositoryStatus", "truncated")},
            "commandsEnabled": commands["enabled"],
            "commands": [
                {k: v for k, v in command.items() if k != "updatedAt"}
                for command in commands["commands"]
            ],
            "vault": memory["vault"],
            "notes": memory["notes"],
            "listedNotes": notes["items"],
            "tasks": tasks["items"],
        }

    def unexpected(self, state: Mapping[str, Any]) -> list[str]:
        """The parts of the state that are not those of a DocGen that was never used."""
        case = self.case
        expected = {
            "database": "UP",
            "activeTasks": 0,
            "projects": [
                {
                    "name": case.project,
                    "repositoryPath": self.repository_path,
                    "repositoryWriteAllowed": True,
                }
            ],
            "repository": {"repositoryStatus": "AVAILABLE", "truncated": False},
            "commandsEnabled": bool(case.commands),
            "commands": [
                {
                    "name": command.name,
                    "line": list(command.line),
                    "timeoutSeconds": COMMAND_SECONDS,
                    "verification": True,
                    "preapproved": False,
                }
                for command in sorted(case.commands, key=lambda command: command.name)
            ],
            "vault": None,
            "notes": dict.fromkeys(("active", "proposed", "internal", "vault", "folders"), 0),
            "listedNotes": [],
            "tasks": [],
        }
        return [
            f"initial state: {name}"
            for name in sorted(expected.keys() | state.keys())
            if state.get(name) != expected.get(name)
        ]

    def plan(self, timeout: float) -> Answer:
        return self.docgen.ask(
            *("plan", self.case.request, "--project", self.case.project),
            *("--model", self.conditions.model),
            timeout=timeout,
        )

    def first_request(self) -> CallRecord | None:
        """It leaves before any answer of the model, so it depends on the initial state alone."""
        return next((record for record in self.relay.records if record.route == CHAT), None)


def _state(status: Mapping[str, Any], name: str) -> str | None:
    return next((c["state"] for c in status["components"] if c["name"] == name), None)


def first_request_problems(first: CallRecord | None, earlier: str | None) -> list[str]:
    """``earlier`` is the hash of the first request in the same case with the same product."""
    if first is None or first.comparable_sha256 is None:
        return []
    found = []
    if earlier is not None and first.comparable_sha256 != earlier:
        found.append("first request: not the one of the earlier executions of this case")
    if not first.options or first.options.get("num_ctx") != CONTEXT_WINDOW:
        found.append("first request: not the expected context window")
    return found
