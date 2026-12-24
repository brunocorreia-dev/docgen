"""Limits of a zone, and what it used, through the control groups of Linux.

Both versions of the interface are in use: the cloud environment has version 1 and the runners of
the CI have version 2.
"""

import contextlib
import os
import signal
import time
from dataclasses import dataclass
from pathlib import Path

ROOT = Path("/sys/fs/cgroup")
PARENT = "docgen-eval"
CONTROLLERS = ("memory", "pids", "cpu")
CPU_PERIOD = 100_000
ENDING = 5.0
"""Seconds that Linux has to end what is left in a group."""


@dataclass(frozen=True)
class Limits:
    memory: int
    """Bytes, counting the files the zone writes: its folders are in memory."""
    processes: int
    cpus: float


class ControlGroup:
    def __init__(self, name: str, limits: Limits) -> None:
        self._unified = (ROOT / "cgroup.controllers").exists()
        if self._unified:
            _enable(ROOT)
            (ROOT / PARENT).mkdir(exist_ok=True)
            _enable(ROOT / PARENT)
            self._folders = {name_: ROOT / PARENT / name for name_ in CONTROLLERS}
        else:
            self._folders = {c: ROOT / c / PARENT / name for c in CONTROLLERS}
        for folder in set(self._folders.values()):
            _create(folder)
        self._limit(limits)

    def _limit(self, limits: Limits) -> None:
        memory, quota = str(limits.memory), str(int(limits.cpus * CPU_PERIOD))
        self._write("pids", "pids.max", str(limits.processes))
        if self._unified:
            self._write("memory", "memory.max", memory)
            self._write("memory", "memory.swap.max", "0", optional=True)
            self._write("cpu", "cpu.max", f"{quota} {CPU_PERIOD}")
        else:
            self._write("memory", "memory.limit_in_bytes", memory)
            self._write("memory", "memory.memsw.limit_in_bytes", memory, optional=True)
            self._write("cpu", "cpu.cfs_period_us", str(CPU_PERIOD))
            self._write("cpu", "cpu.cfs_quota_us", quota)

    def add(self, pid: int) -> None:
        for folder in set(self._folders.values()):
            (folder / "cgroup.procs").write_text(str(pid))

    def processes(self) -> list[int]:
        return [int(pid) for pid in self._read("pids", "cgroup.procs").split()]

    def peak_memory(self) -> int:
        name = "memory.peak" if self._unified else "memory.max_usage_in_bytes"
        return int(self._read("memory", name))

    def memory_kills(self) -> int:
        """Processes the system ended because the zone passed its limit of memory."""
        name = "memory.events" if self._unified else "memory.oom_control"
        return self._counter("memory", name, "oom_kill")

    def refused_processes(self) -> int:
        """How many times a new process was refused because of the limit."""
        return self._counter("pids", "pids.events", "max")

    def remove(self) -> None:
        """Ends whatever is still in the group and removes it."""
        limit = time.monotonic() + ENDING
        while True:
            for pid in self.processes():
                with contextlib.suppress(ProcessLookupError):
                    os.kill(pid, signal.SIGKILL)
            try:
                for folder in set(self._folders.values()):
                    with contextlib.suppress(FileNotFoundError):
                        folder.rmdir()
                return
            except OSError:
                if time.monotonic() > limit:
                    raise
                time.sleep(0.02)

    def _counter(self, controller: str, name: str, field: str) -> int:
        for line in self._read(controller, name).splitlines():
            key, _, value = line.partition(" ")
            if key == field:
                return int(value)
        return 0

    def _read(self, controller: str, name: str) -> str:
        try:
            return (self._folders[controller] / name).read_text()
        except FileNotFoundError:  # already removed
            return "" if name == "cgroup.procs" else "0"

    def _write(self, controller: str, name: str, value: str, *, optional: bool = False) -> None:
        path = self._folders[controller] / name
        if optional and not path.exists():
            return
        path.write_text(value)


def remove_leftovers() -> None:
    """Removes the empty groups of an evaluator that was killed. The ones in use are not empty."""
    for parent in (ROOT / PARENT, *(ROOT / name / PARENT for name in CONTROLLERS)):
        for folder in parent.glob("*/"):
            with contextlib.suppress(OSError):
                folder.rmdir()


def _create(folder: Path) -> None:
    """A new group. The one of an evaluator that was killed has the same name, and may still be
    ending. Only an empty group can be removed, so one that is in use stays, and this raises."""
    limit = time.monotonic() + ENDING
    while True:
        with contextlib.suppress(OSError):
            folder.rmdir()
        try:
            folder.mkdir(parents=True)
            return
        except FileExistsError:
            if time.monotonic() > limit:
                raise
        time.sleep(0.02)


def _enable(folder: Path) -> None:
    (folder / "cgroup.subtree_control").write_text(" ".join(f"+{c}" for c in CONTROLLERS))
