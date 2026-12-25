"""Zones: where the product, the judge and Ollama run (plan, section 10.1).

A zone has no network and sees only the folders it is given. Its programs run as a user without
privileges, within limits. It ends when the evaluator stops it, and also when the evaluator dies.
"""

import contextlib
import itertools
import json
import os
import pwd
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
from collections.abc import Iterable, Mapping, Sequence
from dataclasses import dataclass, field
from pathlib import Path
from types import TracebackType
from typing import Any, Self

from docgen_eval.cgroups import ControlGroup, Limits
from docgen_eval.zone_init import (
    MNT_DETACH,
    MS_NODEV,
    MS_NOSUID,
    MS_PRIVATE,
    MS_REC,
    mount,
    unmount,
)

INIT = Path(__file__).with_name("zone_init.py")
START_TIMEOUT = 20.0
STOP_TIMEOUT = 10.0
KEPT_OUTPUT = 8 * 1024 * 1024

WORK = "/work"
HOME, TEMPORARY = f"{WORK}/home", f"{WORK}/temporary"
PROGRAMS = "/opt/programs"
"""Links to the exact versions the cases use, first in the PATH."""


class ZoneError(Exception):
    """The zone failed, not what runs in it."""


@dataclass(frozen=True)
class Bind:
    source: Path
    target: str
    writable: bool = False


@dataclass(frozen=True)
class Forward:
    """``tcp:127.0.0.1:<port>`` or ``unix:<path>``, both as seen from inside the zone."""

    listen: str
    to: str


@dataclass(frozen=True)
class ZoneSpec:
    name: str
    uid: int
    limits: Limits
    environment: Mapping[str, str]
    binds: Sequence[Bind]
    links: Mapping[str, str] = field(default_factory=dict)
    forwards: Sequence[Forward] = ()

    def message(self, root: Path) -> dict[str, Any]:
        """What the first process of the zone needs to know."""
        user = f"docgen:x:{self.uid}:{self.uid}::{HOME}:/bin/sh\n"
        return {
            "root": str(root),
            "hostname": "zone",
            "uid": self.uid,
            "binds": [
                {"source": str(b.source), "target": b.target, "writable": b.writable}
                for b in self.binds
            ],
            "links": dict(self.links),
            "files": {
                "/etc/passwd": f"root:x:0:0::/:/bin/false\n{user}",
                "/etc/group": f"root:x:0:\ndocgen:x:{self.uid}:\n",
                "/etc/hosts": "127.0.0.1 localhost zone\n",
                "/etc/nsswitch.conf": "passwd: files\ngroup: files\nhosts: files\n",
            },
            "forwards": [{"listen": f.listen, "to": f.to} for f in self.forwards],
        }


# ---------- the evaluator's side ----------


def own_mounts() -> None:
    """What the evaluator mounts from now on disappears with it, even if it is killed.

    It has to be called before the evaluator starts any thread.
    """
    os.unshare(os.CLONE_NEWNS)
    mount(None, "/", None, MS_REC | MS_PRIVATE)


class Area:
    """A folder in memory with a limit of size. The evaluator reads it after the zone is gone."""

    def __init__(self, folder: Path, size: int, files: int = 200_000) -> None:
        self.folder = folder
        self.size = size
        folder.mkdir(parents=True)
        options = f"size={size},nr_inodes={files},mode=755"
        mount("area", str(folder), "tmpfs", MS_NOSUID | MS_NODEV, options)

    def folder_for(self, name: str, uid: int) -> Path:
        path = self.folder / name
        path.mkdir()
        os.chown(path, uid, uid)
        return path

    def close(self) -> None:
        unmount(str(self.folder), MNT_DETACH)
        self.folder.rmdir()

    def __enter__(self) -> Self:
        return self

    def __exit__(self, *_: object) -> None:
        self.close()


def copy_tree(source: Path, target: Path) -> Path:
    """A copy with the same permissions, links and holes. Nothing is followed or opened."""
    command = ["cp", "--archive", "--sparse=always", "--no-target-directory", "--"]
    copied = subprocess.run(  # noqa: S603 - fixed program, over folders of the evaluator
        [*command, str(source), str(target)], capture_output=True, check=False
    )
    if copied.returncode != 0:
        raise OSError("the repository could not be copied")
    return target


def copy_for_a_zone(source: Path, folder: Path) -> Path:
    """A copy of a file of the evaluator, for any user to read. No zone sees a personal folder, and
    that is where a checkout usually is."""
    copy = folder / source.name
    shutil.copyfile(source, copy)
    copy.chmod(0o644)
    return copy


def homes() -> list[Path]:
    """The personal folders of this machine, which no zone may see."""
    return [
        Path(user.pw_dir)
        for user in pwd.getpwall()
        if (user.pw_uid == 0 or user.pw_uid >= 1000) and Path(user.pw_dir) != Path("/")
    ]


def is_personal(path: Path) -> bool:
    real = path.resolve()
    return any(real.is_relative_to(home.resolve()) for home in homes())


@dataclass(frozen=True)
class Machine:
    """The part of the machine that zones see, read only: programs and libraries."""

    binds: tuple[Bind, ...]
    links: Mapping[str, str]

    @classmethod
    def with_programs(cls, names: Iterable[str]) -> Self:
        binds = [Bind(Path("/usr"), "/usr")]
        links: dict[str, str] = {}
        for name in ("bin", "sbin", "lib", "lib32", "lib64", "libx32"):
            folder = Path("/", name)
            if folder.is_symlink():
                links[str(folder)] = str(folder.readlink())
            elif folder.is_dir():
                binds.append(Bind(folder, str(folder)))
        # The library cache, and the settings of the Java of Debian, which live outside /usr.
        for name in ("ld.so.cache", "alternatives", "java-21-openjdk"):
            path = Path("/etc", name)
            if path.exists():
                binds.append(Bind(path, str(path)))
        for name in names:
            program = _program(name)
            links[f"{PROGRAMS}/{name}"] = str(program)
            install = program.parent.parent
            known = [Path(bind.target) for bind in binds]
            if not any(program.is_relative_to(folder) for folder in known):
                binds.append(Bind(install, str(install)))
        return cls(tuple(binds), links)


def _program(name: str) -> Path:
    for folder in os.environ.get("PATH", "/usr/bin").split(":"):
        found = shutil.which(name, path=folder)
        # Not the evaluator's own environment, nor a version installed by one user.
        if found and not is_personal(Path(found)) and not is_personal(Path(found).parent):
            return Path(found).resolve()
    raise ZoneError(f"{name} is not installed for all the users of this machine")


# ---------- a running zone ----------


class Capture:
    """Keeps the beginning of what a program writes.

    The rest is read and dropped: the program never blocks, and never fills the evaluator's memory.
    """

    def __init__(self, keep: int) -> None:
        self._read_end, self.write_end = os.pipe()
        self._keep = keep
        self._kept = bytearray()
        self._changed = threading.Condition()
        self._over = False
        self.cut = False
        self._thread = threading.Thread(target=self._read, daemon=True)
        self._thread.start()

    def _read(self) -> None:
        while chunk := os.read(self._read_end, 64 * 1024):
            with self._changed:
                room = self._keep - len(self._kept)
                self._kept += chunk[:room]
                self.cut = self.cut or len(chunk) > room
                self._changed.notify_all()
        os.close(self._read_end)
        with self._changed:
            self._over = True
            self._changed.notify_all()

    def line(self, timeout: float) -> bytes | None:
        """The first line, as soon as it is complete. None if it does not come."""
        with self._changed:
            self._changed.wait_for(lambda: b"\n" in self._kept or self._over, timeout)
            line, found, _ = bytes(self._kept).partition(b"\n")
            return line if found else None

    def finish(self, grace: float = 1.0) -> bytes:
        """Everything, once the program ended.

        A process it left behind may still hold the other end, so this does not wait for ever.
        """
        with self._changed:
            self._changed.wait_for(lambda: self._over, grace)
            return bytes(self._kept)


@dataclass(frozen=True)
class Result:
    code: int | None
    """The exit code, negative for a signal. None if the time was over."""
    output: bytes
    errors: bytes
    seconds: float


class Command:
    """A program running in a zone."""

    def __init__(self, zone: "Zone", number: int, keep: int) -> None:
        self._zone = zone
        self.number = number
        self.output = Capture(keep)
        self.errors = Capture(keep)
        self._started = time.monotonic()
        self._done = threading.Event()
        self._code: int | None = None
        self._reason: str | None = None

    def wait(self, timeout: float) -> Result:
        in_time = self._done.wait(timeout)
        seconds = time.monotonic() - self._started
        if not in_time:
            self.kill()
            if not self._done.wait(STOP_TIMEOUT):
                raise ZoneError("a program did not end")
        if self._code is None or self._reason:
            raise ZoneError(self._reason or "the zone ended before the program")
        code = self._code if in_time else None
        return Result(code, self.output.finish(), self.errors.finish(), seconds)

    def running(self) -> bool:
        return not self._done.is_set()

    def kill(self) -> None:
        self._zone.tell({"kill": self.number})

    def ended(self, code: int | None, reason: str | None) -> None:
        self._code, self._reason = code, reason
        self._done.set()


@dataclass(frozen=True)
class Usage:
    peak_memory: int
    memory_kills: int
    refused_processes: int


class Zone:
    def __init__(self, spec: ZoneSpec) -> None:
        if any(user.pw_uid == spec.uid for user in pwd.getpwall()):
            raise ZoneError("a zone needs a user that this machine does not have")
        if any(is_personal(bind.source) for bind in spec.binds):
            raise ZoneError("a zone may not see a personal folder of this machine")
        self.spec = spec
        self.usage = Usage(0, 0, 0)
        self._numbers = itertools.count(1)
        self._commands: dict[int, Command] = {}
        self._lock = threading.Lock()
        self._group: ControlGroup | None = None
        self._process: subprocess.Popen[bytes] | None = None
        self._control, self._theirs = socket.socketpair(socket.AF_UNIX, socket.SOCK_SEQPACKET)
        self._listener = threading.Thread(target=self._listen, daemon=True)

    def __enter__(self) -> Self:
        try:
            self._begin()
        except BaseException:
            self.stop()
            raise
        return self

    def __exit__(
        self,
        kind: type[BaseException] | None,
        error: BaseException | None,
        trace: TracebackType | None,
    ) -> None:
        self.stop()

    def _begin(self) -> None:
        self._group = ControlGroup(self.spec.name, self.spec.limits)
        descriptor = self._theirs.fileno()
        self._process = subprocess.Popen(  # noqa: S603 - this module's own program
            [sys.executable, "-I", "-S", str(INIT), str(descriptor)],
            env={},
            cwd="/",
            stdin=subprocess.DEVNULL,
            pass_fds=[descriptor],
            # A Ctrl+C is for the evaluator, which then stops the zone in order.
            start_new_session=True,
        )
        self._theirs.close()
        # It waits for the message, so the limits are in force before it does anything.
        self._group.add(self._process.pid)
        self._control.settimeout(START_TIMEOUT)
        # The mount hides this folder inside the zone only, so any empty folder serves.
        self._control.send(json.dumps(self.spec.message(Path("/mnt"))).encode())
        for expected in ("init", "ready"):
            waited = time.monotonic()
            answer = self._receive()
            if expected not in answer:
                waited = time.monotonic() - waited
                reason = "it ended" if waited < START_TIMEOUT else "it did not answer"
                raise ZoneError(f"the zone did not start: {answer.get('failed', reason)}")
        self._control.settimeout(None)
        self._listener.start()

    def start(
        self,
        argv: Sequence[str],
        *,
        cwd: str = "/",
        environment: Mapping[str, str] | None = None,
        stdin: bytes = b"",
        keep: int = KEPT_OUTPUT,
    ) -> Command:
        command = Command(self, next(self._numbers), keep)
        with self._lock:
            self._commands[command.number] = command
        reader = os.memfd_create("stdin")
        writers = (command.output.write_end, command.errors.write_end)
        try:
            with open(os.dup(reader), "wb") as file:
                file.write(stdin)
            os.lseek(reader, 0, os.SEEK_SET)
            message = {
                "run": command.number,
                "argv": list(argv),
                "cwd": cwd,
                "env": {**self.spec.environment, **(environment or {})},
            }
            self.tell(message, (reader, *writers))
        finally:
            for descriptor in (reader, *writers):
                os.close(descriptor)
        return command

    def run(self, argv: Sequence[str], *, timeout: float, **options: Any) -> Result:
        return self.start(argv, **options).wait(timeout)

    def tell(self, message: Mapping[str, Any], descriptors: Sequence[int] = ()) -> None:
        try:
            socket.send_fds(self._control, [json.dumps(message).encode()], list(descriptors))
        except OSError as error:
            raise ZoneError("the zone is not running") from error

    def _receive(self) -> dict[str, Any]:
        try:
            data = self._control.recv(64 * 1024)
        except OSError:
            data = b""
        return dict(json.loads(data)) if data else {}

    def _listen(self) -> None:
        while message := self._receive():
            with self._lock:
                command = self._commands.pop(message.get("ended", 0), None)
            if command:
                command.ended(message["code"], message.get("reason"))
        with self._lock:
            left, self._commands = list(self._commands.values()), {}
        for command in left:
            command.ended(None, None)

    def processes(self) -> list[int]:
        return self._group.processes() if self._group else []

    def memory_kills(self) -> int:
        """Until now. A zone that lasts for many executions is asked before and after each one."""
        return self._group.memory_kills() if self._group else self.usage.memory_kills

    def stop(self) -> None:
        """Ends every process of the zone, and proves it."""
        with contextlib.suppress(OSError):
            self._control.shutdown(socket.SHUT_RDWR)
        if self._listener.is_alive():
            self._listener.join()
        self._control.close()
        self._theirs.close()
        if self._process and self._process.returncode is None:
            try:
                self._process.wait(STOP_TIMEOUT)
            except subprocess.TimeoutExpired:
                self._process.send_signal(signal.SIGKILL)
                self._process.wait()
        if self._group:
            group, self._group = self._group, None
            self.usage = Usage(group.peak_memory(), group.memory_kills(), group.refused_processes())
            group.remove()
            if left := processes_of(self.spec.uid):
                raise ZoneError(f"{len(left)} processes of the zone are still alive")


def processes_of(uid: int) -> list[int]:
    """Every process of this machine that runs as this user."""
    found = []
    for folder in Path("/proc").iterdir():
        if folder.name.isdigit():
            with contextlib.suppress(OSError):  # it ended meanwhile
                if folder.stat().st_uid == uid:
                    found.append(int(folder.name))
    return found
