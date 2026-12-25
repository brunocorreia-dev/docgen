"""The first process of a zone (plan, section 10.1).

The evaluator starts it as root, with one socket. It leaves the namespaces of the machine, builds a
file system with only what it was told to, and then stays as process 1 of the zone:

- it starts the commands the evaluator sends, always as the user of the zone;
- it forwards the port of Ollama to the relay, the only way out of the zone;
- when the evaluator closes the socket or dies, it ends, and Linux ends everything in the zone.

It is started with ``python -I zone_init.py <descriptor>`` and uses the standard library only.
After the root changes no module can be imported any more, so all of them are imported here.
"""

import asyncio
import contextlib
import ctypes
import encodings.ascii
import encodings.idna
import encodings.latin_1  # noqa: F401
import fcntl
import json
import os
import resource
import signal
import socket
import struct
import subprocess
import sys
from pathlib import Path
from typing import Any

MAX_MESSAGE = 1024 * 1024
CLONE_NEWCGROUP = 0x02000000
MS_RDONLY, MS_NOSUID, MS_NODEV, MS_NOEXEC = 1, 2, 4, 8
MS_REMOUNT, MS_BIND, MS_REC, MS_PRIVATE = 32, 4096, 16384, 1 << 18
MNT_DETACH = 2
PR_SET_PDEATHSIG, PR_SET_NO_NEW_PRIVS = 1, 38
SIOCGIFFLAGS, SIOCSIFFLAGS, IFF_UP = 0x8913, 0x8914, 1
DEVICES = ("null", "zero", "full", "random", "urandom")

_libc = ctypes.CDLL(None, use_errno=True)


def _call(name: str, *arguments: Any) -> None:
    if getattr(_libc, name)(*arguments) != 0:
        error = ctypes.get_errno()
        raise OSError(error, f"{name}: {os.strerror(error)}")


def mount(source: str | None, target: str, kind: str | None, flags: int, data: str = "") -> None:
    try:
        _call(
            "mount",
            source.encode() if source else None,
            target.encode(),
            kind.encode() if kind else None,
            ctypes.c_ulong(flags),
            data.encode() or None,
        )
    except OSError as error:
        raise OSError(error.errno, f"{error.strerror} ({target})") from None


def unmount(target: str, flags: int = 0) -> None:
    _call("umount2", target.encode(), flags)


# ---------- the file system ----------


def build_root(spec: dict[str, Any]) -> None:
    """A new root with nothing but what the specification lists, in place of the machine's."""
    root = Path(spec["root"])
    mount(None, "/", None, MS_REC | MS_PRIVATE)
    mount("zone", str(root), "tmpfs", MS_NOSUID | MS_NODEV, "size=1m,mode=755")
    for bind in spec["binds"]:
        _bind(Path(bind["source"]), _inside(root, bind["target"]), writable=bind["writable"])
    for name, text in spec["files"].items():
        file = _inside(root, name)
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text)
    for name, target in spec["links"].items():
        link = _inside(root, name)
        link.parent.mkdir(parents=True, exist_ok=True)
        link.symlink_to(target)
    _devices(root / "dev")
    (root / "proc").mkdir()
    # hidepid: the programs of the zone see their own processes only, not this one.
    mount("proc", str(root / "proc"), "proc", MS_NOSUID | MS_NODEV | MS_NOEXEC, "hidepid=2")
    os.chdir(root)
    # Both arguments may be the same folder: the old root ends up over the new one, and leaves.
    _call("pivot_root", b".", b".")
    unmount(".", MNT_DETACH)
    os.chdir("/")
    mount(None, "/", None, MS_REMOUNT | MS_RDONLY | MS_NOSUID | MS_NODEV)


def _inside(root: Path, name: str) -> Path:
    return root / name.lstrip("/")


def _bind(source: Path, target: Path, *, writable: bool) -> None:
    if source.is_dir():
        target.mkdir(parents=True, exist_ok=True)
    else:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.touch()
    # Not recursive: what is mounted under the source on the machine does not come along.
    mount(str(source), str(target), None, MS_BIND)
    flags = MS_NOSUID | MS_NODEV | (0 if writable else MS_RDONLY)
    mount(None, str(target), None, MS_REMOUNT | MS_BIND | flags)


def _devices(folder: Path) -> None:
    folder.mkdir()
    for name in DEVICES:
        (folder / name).touch()
        mount(f"/dev/{name}", str(folder / name), None, MS_BIND)
        mount(None, str(folder / name), None, MS_REMOUNT | MS_BIND | MS_NOSUID | MS_NOEXEC)
    for name, target in (("fd", ""), ("stdin", "/0"), ("stdout", "/1"), ("stderr", "/2")):
        (folder / name).symlink_to(f"/proc/self/fd{target}")
    (folder / "shm").mkdir()
    mount("shm", str(folder / "shm"), "tmpfs", MS_NOSUID | MS_NODEV, "size=16m,mode=1777")


def set_memory_priority(score: int) -> None:
    """How likely Linux is to end this process, and those it starts from now on, to free memory.

    The programs of the zone get the highest value, so that they end before the zone itself.
    """
    Path("/proc/self/oom_score_adj").write_text(str(score))


def loopback_up() -> None:
    """A new network has one interface, loopback, and it starts off."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
        request = struct.pack("16sH14s", b"lo", 0, b"")
        flags = struct.unpack("16sH14s", fcntl.ioctl(probe, SIOCGIFFLAGS, request))[1]
        fcntl.ioctl(probe, SIOCSIFFLAGS, struct.pack("16sH14s", b"lo", flags | IFF_UP, b""))


# ---------- process 1 ----------


class Init:
    def __init__(self, control: socket.socket, uid: int) -> None:
        self._control = control
        self._uid = uid
        self._commands: dict[int, int] = {}
        self._over = asyncio.Event()

    async def run(self, forwards: list[dict[str, str]]) -> None:
        loop = asyncio.get_running_loop()
        loop.add_signal_handler(signal.SIGCHLD, self._reap)
        # When hundreds of programs end at once, the channel that wakes the loop gets full. Python
        # would report that from inside of the signal handler, which can freeze this process. There
        # is nothing to report: a full channel wakes the loop too, and _reap waits for everyone.
        signal.set_wakeup_fd(signal.set_wakeup_fd(-1), warn_on_full_buffer=False)
        loop.add_reader(self._control.fileno(), self._message)
        for forward in forwards:
            await _listen(forward["listen"], forward["to"])
        self._tell({"ready": True})
        await self._over.wait()

    def _tell(self, message: dict[str, Any]) -> None:
        with contextlib.suppress(OSError):
            self._control.send(json.dumps(message).encode())

    def _message(self) -> None:
        try:
            data, descriptors, _, _ = socket.recv_fds(self._control, MAX_MESSAGE, 3)
        except OSError:
            data, descriptors = b"", []
        if not data:
            self._over.set()
            return
        message = json.loads(data)
        if "run" in message:
            self._start(message, descriptors)
        elif "kill" in message:
            self._kill(message["kill"])
        for descriptor in descriptors:
            os.close(descriptor)

    def _start(self, message: dict[str, Any], descriptors: list[int]) -> None:
        number = message["run"]
        set_memory_priority(1000)
        try:
            process = subprocess.Popen(  # noqa: S603 - without privileges, and in the zone
                message["argv"],
                env=message["env"],
                cwd=message["cwd"],
                stdin=descriptors[0],
                stdout=descriptors[1],
                stderr=descriptors[2],
                user=self._uid,
                group=self._uid,
                extra_groups=[],
                umask=0o022,
                start_new_session=True,
            )
        except (OSError, subprocess.SubprocessError) as error:
            self._tell({"ended": number, "code": 127, "reason": str(error)})
            return
        finally:
            set_memory_priority(0)
        self._commands[process.pid] = number
        process.returncode = 0  # process 1 waits for everyone, so this object must not

    def _kill(self, number: int) -> None:
        for pid, command in self._commands.items():
            if command == number:
                with contextlib.suppress(ProcessLookupError):
                    os.killpg(pid, signal.SIGKILL)

    def _reap(self) -> None:
        """Waits for the commands, and for the processes they left behind."""
        while True:
            try:
                pid, status = os.waitpid(-1, os.WNOHANG)
            except ChildProcessError:
                return
            if pid == 0:
                return
            number = self._commands.pop(pid, None)
            if number is not None:
                self._tell({"ended": number, "code": os.waitstatus_to_exitcode(status)})


async def _listen(listen: str, to: str) -> None:
    async def forward(reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
        with contextlib.suppress(OSError):
            their_reader, their_writer = await _connect(to)
            await asyncio.gather(_copy(reader, their_writer), _copy(their_reader, writer))
        writer.close()

    kind, address = listen.split(":", 1)
    if kind == "unix":
        await asyncio.start_unix_server(forward, address)
    else:
        host, port = address.split(":")
        listener = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        listener.bind((host, int(port)))
        await asyncio.start_server(forward, sock=listener)


async def _connect(to: str) -> tuple[asyncio.StreamReader, asyncio.StreamWriter]:
    kind, address = to.split(":", 1)
    if kind == "unix":
        return await asyncio.open_unix_connection(address)
    host, port = address.split(":")
    return await asyncio.open_connection(host, int(port))


async def _copy(reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
    """Until one side ends. The end is passed on, so an engine that gives up reaches the relay."""
    with contextlib.suppress(OSError):
        while data := await reader.read(64 * 1024):
            writer.write(data)
            await writer.drain()
    with contextlib.suppress(OSError):
        writer.write_eof()


def main() -> int:
    control = socket.socket(fileno=int(sys.argv[1]))
    try:
        return _zone(control, json.loads(control.recv(MAX_MESSAGE)))
    except Exception as error:
        with contextlib.suppress(OSError):
            control.send(json.dumps({"failed": f"{type(error).__name__}: {error}"}).encode())
        return 1


def _zone(control: socket.socket, spec: dict[str, Any]) -> int:
    # A crash in the zone may not start the crash handler of the machine. For Linux, 1 is "never",
    # while 0 still starts a handler.
    resource.setrlimit(resource.RLIMIT_CORE, (1, 1))
    os.unshare(
        os.CLONE_NEWNS
        | os.CLONE_NEWPID
        | os.CLONE_NEWNET
        | os.CLONE_NEWIPC
        | os.CLONE_NEWUTS
        | CLONE_NEWCGROUP
    )
    child = os.fork()
    if child:
        # Still outside: this process only waits, so that its end is the end of the zone. It says
        # nothing to the evaluator, because either of the two can be the first to go on.
        control.close()
        _, status = os.waitpid(child, 0)
        return min(abs(os.waitstatus_to_exitcode(status)), 255)
    _call("prctl", PR_SET_PDEATHSIG, signal.SIGKILL, 0, 0, 0)
    _call("prctl", PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0)
    socket.sethostname(spec["hostname"])
    build_root(spec)
    loopback_up()
    asyncio.run(Init(control, spec["uid"]).run(spec["forwards"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
