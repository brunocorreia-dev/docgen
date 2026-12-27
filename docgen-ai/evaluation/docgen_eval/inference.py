"""Ollama in a zone of its own, without a network (plan, section 10.1).

The evaluator reaches it through a Unix socket, and nobody else does. A model that runs somewhere
else has no way to answer from there. The simulated one works in the same zone, so what is tried
with it is what a real one will use.
"""

import contextlib
import dataclasses
import shutil
import time
from collections.abc import Mapping
from dataclasses import dataclass, field
from pathlib import Path
from types import TracebackType
from typing import Self

from docgen_eval.case import own
from docgen_eval.cgroups import Limits
from docgen_eval.environment import defects
from docgen_eval.journal import private_folder, remove_left, write_private
from docgen_eval.provider import ENVIRONMENT, Provider, ProviderError
from docgen_eval.zone import (
    HOME,
    PROGRAMS,
    TEMPORARY,
    WORK,
    Area,
    Bind,
    Command,
    Forward,
    Machine,
    Zone,
    ZoneSpec,
)

GIB = 1024**3
SERVE = "/serve"
SOCKET = "ollama.sock"
PORT = "tcp:127.0.0.1:11434"
"""Where Ollama listens when nothing is said to it. It only exists inside the zone."""
READY_SECONDS = 60.0
LOG = f"{WORK}/log"
KEPT_LOG = 64 * 1024


@dataclass(frozen=True)
class Server:
    """A program that answers as Ollama, and what its zone needs to have."""

    argv: tuple[str, ...]
    binds: tuple[Bind, ...]
    environment: Mapping[str, str] = field(default_factory=dict)
    simulated: bool = False


def installed(ollama: Path, models: Path) -> Server:
    """The real one, from the folder with its ``bin`` and ``lib``. It only reads the models."""
    return Server(
        argv=("/ollama/bin/ollama", "serve"),
        binds=(Bind(ollama, "/ollama"), Bind(models, "/models")),
        environment={**ENVIRONMENT, "OLLAMA_MODELS": "/models", "OLLAMA_NOPRUNE": "1"},
    )


@dataclass(frozen=True)
class Room:
    """What Ollama may use. The rest of the memory is for DocGen and for the system."""

    limits: Limits = field(default_factory=lambda: Limits(memory=10 * GIB, processes=1024, cpus=4))
    disk: int = GIB
    uid: int = 61003


class Inference:
    """The provider of a session. It starts again if it ended between two executions."""

    def __init__(
        self, server: Server, machine: Machine, folder: Path, room: Room | None = None
    ) -> None:
        self.server = server
        self.starts = 0
        self._machine = machine
        self._folder = private_folder(folder)
        self._room = room or Room()
        self._stack = contextlib.ExitStack()
        self._zone: Zone | None = None
        self._command: Command | None = None
        self.provider = Provider(
            address=self._folder / "serve" / SOCKET,
            environment=server.environment,
            simulated=server.simulated,
        )

    def __enter__(self) -> Self:
        for name in ("serve", "area"):
            remove_left(self._folder / name)
        self.ready()
        return self

    def __exit__(
        self,
        kind: type[BaseException] | None,
        error: BaseException | None,
        trace: TracebackType | None,
    ) -> None:
        self._stop()

    def ready(self) -> None:
        """Starts Ollama, unless it is there. It is asked, because the news of its end may come
        after the end."""
        if self._command and self._command.running():
            with contextlib.suppress(ProviderError):
                self.provider.version()
                return
        self._stop()
        self.starts += 1
        with contextlib.ExitStack() as stack:
            self._start(stack)
            self._stack = stack.pop_all()

    def _start(self, stack: contextlib.ExitStack) -> None:
        serve = private_folder(self._folder / "serve")
        stack.callback(shutil.rmtree, serve)
        area = stack.enter_context(Area(self._folder / "area", self._room.disk))
        for name in ("home", "temporary"):
            area.folder_for(name, self._room.uid)
        stack.callback(self._keep_log, area.folder / Path(LOG).name)
        own(area.folder, self._room.uid)
        self._zone = stack.enter_context(Zone(self.spec(area.folder, serve)))
        logged = ("/bin/sh", "-c", f'exec "$0" "$@" >{LOG} 2>&1', *self.server.argv)
        self._command = self._zone.start(logged, cwd=HOME)
        limit = time.monotonic() + READY_SECONDS
        while True:
            try:
                self.provider.version()
                return
            except ProviderError:
                if not self._command.running() or time.monotonic() > limit:
                    raise
            time.sleep(0.05)

    def check(self, folder: Path) -> list[str]:
        """What is wrong with the zone. The limit of memory is tried with a smaller one: to fill
        the real one would take the memory of the whole machine."""
        place = private_folder(folder)
        serve = private_folder(place / "serve")
        with Area(place / "area", self._room.disk) as area:
            for name in ("home", "temporary"):
                area.folder_for(name, self._room.uid)
            spec = self.spec(area.folder, serve)
            limits = dataclasses.replace(spec.limits, memory=2 * self._room.disk)
            return defects(
                dataclasses.replace(spec, limits=limits),
                (HOME, TEMPORARY),
                (TEMPORARY, self._room.disk),
                place / "hidden",
            )

    def spec(self, area: Path, serve: Path) -> ZoneSpec:
        return ZoneSpec(
            name=f"inference-{self._room.uid}",
            uid=self._room.uid,
            limits=self._room.limits,
            environment={
                "PATH": f"{PROGRAMS}:/usr/bin:/bin",
                "HOME": HOME,
                "TMPDIR": TEMPORARY,
                "LC_ALL": "C.UTF-8",
                **self.server.environment,
            },
            binds=(
                *self._machine.binds,
                *self.server.binds,
                Bind(area, WORK, writable=True),
                # Only the first process of the zone, which makes the socket, can enter there.
                Bind(serve, SERVE, writable=True),
            ),
            links={**self._machine.links, "/tmp": TEMPORARY},  # noqa: S108 - inside the zone
            forwards=(Forward(f"unix:{SERVE}/{SOCKET}", PORT),),
        )

    def _keep_log(self, log: Path) -> None:
        """The end of it, for a person to read. It is not published."""
        with contextlib.suppress(FileNotFoundError), log.open("rb") as file:
            file.seek(max(log.stat().st_size - KEPT_LOG, 0))
            # The ones of the earlier sessions are there too.
            number = len(list(self._folder.glob("ollama-*.txt"))) + 1
            write_private(self._folder / f"ollama-{number}.txt", file.read())

    def _stop(self) -> None:
        stack, self._stack = self._stack, contextlib.ExitStack()
        self._command = None
        stack.close()

    def processes(self) -> list[int]:
        return self._zone.processes() if self._zone else []

    def memory_kills(self) -> int:
        return self._zone.memory_kills() if self._zone else 0
