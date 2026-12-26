"""What an execution took: the machine, the memory and the time (plan, section 9).

Everything comes from what the system, Ollama and DocGen already say. A measure that is not there
is said to be unknown, and is never filled with a guess.
"""

import contextlib
import mmap
import os
import platform
import shutil
import subprocess
import threading
from collections import Counter
from collections.abc import Callable, Iterable, Mapping, Sequence
from pathlib import Path
from typing import Any, Protocol, Self

from docgen_eval.relay import CHAT, CallRecord

FLAGS = ("avx", "avx2", "avx512f", "avx512_vnni", "avx_vnni", "amx_int8", "asimd", "sve")
"""The instructions that change the speed of a model without a video card."""
INTERVAL = 1.0
KIB = 1024


def machine(programs: Iterable[str] = ()) -> dict[str, Any]:
    """The computer, and the version of these programs, without anything that says whose it is."""
    processor = _fields(Path("/proc/cpuinfo").read_text(), ":")
    memory = _fields(Path("/proc/meminfo").read_text(), ":")
    flags = set((processor.get("flags") or processor.get("Features") or "").split())
    system = _fields(Path("/etc/os-release").read_text(), "=")
    return {
        "processor": processor.get("model name") or platform.machine(),
        "cores": len(os.sched_getaffinity(0)),
        "instructions": [name for name in FLAGS if name in flags],
        "memoryBytes": _kib(memory["MemTotal"]),
        "availableBytes": _kib(memory["MemAvailable"]),
        "swapBytes": _kib(memory["SwapTotal"]),
        "system": system.get("PRETTY_NAME", "Linux").strip('"'),
        "kernel": platform.release(),
        "limits": _limits(),
        "video": _video(),
        "programs": {name: _version(name) for name in programs},
    }


def _version(program: str) -> str:
    result = subprocess.run(  # noqa: S603 - the programs of the cases
        [shutil.which(program) or program, "--version"],
        capture_output=True,
        text=True,
        check=True,
        timeout=30,
    )
    return result.stdout.partition("\n")[0].strip()


def _fields(text: str, separator: str) -> dict[str, str]:
    """The first value of each name, as these files repeat them for each processor."""
    found: dict[str, str] = {}
    for line in text.splitlines():
        name, _, value = line.partition(separator)
        found.setdefault(name.strip(), value.strip())
    return found


def _kib(value: str) -> int:
    return int(value.split()[0]) * KIB


def _limits() -> dict[str, str | None]:
    """The limits of the environment itself, which may be less than the computer has."""
    names = {
        "memory": ("memory.max", "memory/memory.limit_in_bytes"),
        "processor": ("cpu.max", "cpu/cpu.cfs_quota_us"),
    }
    found: dict[str, str | None] = {}
    for name, files in names.items():
        found[name] = None
        for file in files:
            with contextlib.suppress(OSError):
                found[name] = (Path("/sys/fs/cgroup") / file).read_text().strip()
    return found


def _video() -> list[str] | None:
    """The video cards and their memory, or None if no tool of a maker sees one."""
    program = shutil.which("nvidia-smi")
    if program is None:
        return None
    query = ["--query-gpu=name,memory.total", "--format=csv,noheader"]
    result = subprocess.run(  # noqa: S603 - fixed arguments
        [program, *query], capture_output=True, text=True, check=False, timeout=30
    )
    return result.stdout.strip().splitlines() or None if result.returncode == 0 else None


# ---------- memory ----------


def _role(arguments: Sequence[str]) -> str:
    program = Path(arguments[0]).name if arguments else ""
    if program == "docgen-cli":
        return "java" if "serve" in arguments[1:2] else "client"
    if program.startswith("docgen-engine"):
        return "engine"
    return "zone" if any(argument.endswith("zone_init.py") for argument in arguments) else "command"


def _memory(pid: int) -> int:
    """What the process has in memory, with the part it shares divided among those who share it."""
    for line in Path(f"/proc/{pid}/smaps_rollup").read_text().splitlines():
        if line.startswith("Pss:"):
            return _kib(line.partition(":")[2])
    return 0


def _resident(pid: int) -> int:
    """The same, but what it shares counts whole. The system only reads a counter for it: to walk
    the pages of a model of 20 GiB, once a second, would take a tenth of a core from the model."""
    return int(Path(f"/proc/{pid}/statm").read_text().split()[1]) * mmap.PAGESIZE


class Ollama(Protocol):
    """What the evaluator sees of the zone of Ollama."""

    def processes(self) -> Iterable[int]: ...

    def memory_kills(self) -> int:
        """How many processes the system ended there, for lack of memory, since it began."""
        ...


class Sampler:
    """The most memory each part had, read once a second while the product works."""

    def __init__(self, product: Callable[[], Iterable[int]], ollama: Ollama | None = None) -> None:
        self._product = product
        self._ollama = ollama
        self._killed_before = ollama.memory_kills() if ollama else 0
        self._peaks: Counter[str] = Counter()
        self._engines: set[int] = set()
        self._over = threading.Event()
        self._thread = threading.Thread(target=self._watch, daemon=True)

    def __enter__(self) -> Self:
        self._thread.start()
        return self

    def __exit__(self, *_: object) -> None:
        self._over.set()
        self._thread.join()

    def _watch(self) -> None:
        while True:
            self.look()
            if self._over.wait(INTERVAL):
                return

    def look(self) -> None:
        now: Counter[str] = Counter()
        for pid in self._product():
            with contextlib.suppress(OSError):  # it ended meanwhile
                arguments = Path(f"/proc/{pid}/cmdline").read_bytes().decode(errors="replace")
                role = _role(arguments.split("\0"))
                now[role] += _memory(pid)
                if role == "engine":
                    self._engines.add(pid)
        for pid in self._ollama.processes() if self._ollama else ():
            with contextlib.suppress(OSError):
                now["ollama"] += _resident(pid)
        now["together"] = sum(now[part] for part in ("java", "engine", "command", "ollama"))
        for part, size in now.items():
            self._peaks[part] = max(self._peaks[part], size)

    @property
    def engines(self) -> int:
        """How many engines there were. More than one says that DocGen had to start it again."""
        return len(self._engines)

    @property
    def ollama_kills(self) -> int | None:
        """The processes of Ollama that the system ended meanwhile, for lack of memory. None if
        nobody can see them. Ollama itself only says that the model stopped."""
        return self._ollama.memory_kills() - self._killed_before if self._ollama else None

    def peaks(self) -> dict[str, int | None]:
        """In bytes. None is a part that could not be seen."""
        parts = ("java", "engine", "command", "together")
        ollama = self._peaks["ollama"] if self._ollama else None
        return {**{part: self._peaks[part] for part in parts}, "ollama": ollama}


# ---------- time ----------


def times(
    calls: Sequence[CallRecord], operations: Iterable[Mapping[str, Any]], seconds: float
) -> dict[str, float]:
    """Where the time of the product went, in seconds. The parts add up to ``seconds``.

    A call counts once: as a correction, if it came after a verification that failed; as an extra
    attempt, if the answer before it was not valid; or by what the model did in it. What is left is
    DocGen itself with the tools of the agents, which happen between one call and the next.
    """
    parts = dict.fromkeys(
        ("load", "prompt", "output", "attempts", "corrections", "commands", "docgen"), 0.0
    )
    correcting = False
    for call in calls:
        if call.route != CHAT or call.ended == "refused":
            continue
        wall = call.wall_ms or 0.0
        if call.agent in ("debugger", "reviewer", "documenter", "memory"):
            # The debugger only works after a failure, and the others only when nothing fails.
            correcting = call.agent == "debugger"
        if correcting:
            parts["corrections"] += wall
        elif (call.attempt or 1) > 1:
            parts["attempts"] += wall
        else:
            load, prompt = call.load_ms or 0.0, call.prompt_ms or 0.0
            parts["load"] += load
            parts["prompt"] += prompt
            parts["output"] += max(wall - load - prompt, 0.0)
    for operation in operations:
        command = operation.get("command") or {}
        parts["commands"] += command.get("durationMillis") or 0
    parts = {name: value / 1000 for name, value in parts.items()}
    parts["docgen"] = max(seconds - sum(parts.values()), 0.0)
    return {**{name: round(value, 3) for name, value in parts.items()}, "total": round(seconds, 3)}
