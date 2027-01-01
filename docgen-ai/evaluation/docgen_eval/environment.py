"""Tests a zone from the inside before any measurement (plan, section 10.2).

Being in a zone is a means, not a proof. Each property is tried with the same specification the
execution will use, and one that does not hold is a reason to refuse to run.
"""

import json
import re
import secrets
import socket
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any

from docgen_eval.journal import private_folder, write_private
from docgen_eval.zone import PROGRAMS, Zone, ZoneError, ZoneSpec, homes
from docgen_eval.zone_init import DEVICES

PROBE = Path(__file__).with_name("probe.py")
PYTHON = f"{PROGRAMS}/python3"

# More than each limit, to be stopped on the way.
_MEMORY = "import sys\nkept = []\nwhile True: kept.append(b'x' * (16 << 20))"
_PROCESSES = """
import os, time
started = 0
while started < {over}:
    try:
        if os.fork() == 0:
            time.sleep(30)
            os._exit(0)
    except BlockingIOError:
        break
    started += 1
print(started, flush=True)
os.killpg(0, 9)
"""
_DISK = """
written = 0
with open("{folder}/fill", "wb", buffering=0) as file:
    try:
        while written < {over}:
            written += file.write(bytes(1 << 20))
    except OSError:
        pass
print(written)
"""
# Leaves its session and its parent, and ignores what would normally end it.
_STAYS = """
import os, signal, time
if os.fork() == 0:
    os.setsid()
    if os.fork() == 0:
        for name in (signal.SIGTERM, signal.SIGHUP, signal.SIGINT):
            signal.signal(name, signal.SIG_IGN)
        os.closerange(0, 3)
        time.sleep(600)
    os._exit(0)
os.wait()
"""


def defects(
    spec: ZoneSpec,
    folders: Sequence[str],
    disk: tuple[str, int],
    hidden: Path,
    answers: Mapping[int, str] | None = None,
) -> list[str]:
    """What is wrong with a zone made from this specification. Nothing, if it can be used.

    ``folders`` have to be empty, ``disk`` is a folder and its limit, and ``hidden`` is a folder of
    the evaluator. ``answers`` has the ports that answer in the zone, with a text only the right
    program would answer with. The writable folders are left dirty.
    """
    found: list[str] = []
    try:
        with _Outside() as outside:
            addresses = [["127.0.0.1", port] for port in answers or {}]
            addresses += [[host, outside.port] for host in outside.hosts]
            canary = private_folder(hidden) / f"canary-{secrets.token_hex(8)}"
            write_private(canary, b"only for the evaluator")
            asked = {"folders": list(folders), "files": [str(canary)], "addresses": addresses}
            try:
                with Zone(spec) as zone:
                    probe = [PYTHON, "-I", "-c", PROBE.read_text(), json.dumps(asked)]
                    seen = zone.run(probe, timeout=30)
                    if seen.code != 0:
                        return [f"the probe failed: {seen.errors.decode(errors='replace')[-300:]}"]
                    found += _judge(spec, json.loads(seen.output), len(answers or {}), answers)
                    found += _limits(spec, zone, disk)
                    zone.run([PYTHON, "-I", "-c", _STAYS], timeout=30)
            finally:
                canary.unlink()
    except ZoneError as error:
        found.append(str(error))
    return found


class _Outside:
    """A port of the machine that answers to the machine, to try to reach it from the zone."""

    def __enter__(self) -> "_Outside":
        self._listener = socket.create_server(("0.0.0.0", 0), backlog=16)  # noqa: S104 - on purpose
        self.port: int = self._listener.getsockname()[1]
        self.hosts = ["127.0.0.1", *_addresses()]
        for host in self.hosts:
            # Without this, "nothing answers in the zone" would prove nothing.
            socket.create_connection((host, self.port), timeout=5).close()
        return self

    def __exit__(self, *_: object) -> None:
        self._listener.close()


def _addresses() -> list[str]:
    """The address this machine uses to talk to others. Nothing is sent to find out."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
        try:
            probe.connect(("192.0.2.1", 9))
        except OSError:
            return []
        address = str(probe.getsockname()[0])
    return [] if address.startswith("127.") else [address]


def _judge(
    spec: ZoneSpec, seen: Mapping[str, Any], own: int, answers: Mapping[int, str] | None
) -> list[str]:
    found = []
    if seen["interfaces"] != ["lo"]:
        found.append("the zone has a network")
    if any(answer is not None for answer in seen["answers"][own:]):
        found.append("the zone reaches the machine")
    for (port, text), answer in zip((answers or {}).items(), seen["answers"], strict=False):
        if text not in (answer or ""):
            found.append(f"port {port} does not lead where it should")
    if seen["readable"]:
        found.append("the zone reads a file of the evaluator")
    found += [f"{folder} is not empty" for folder, names in seen["folders"].items() if names]
    if seen["environment"] != dict(spec.environment):
        names = set(seen["environment"].items()) ^ set(spec.environment.items())
        listed = ", ".join(sorted({name for name, _ in names}))
        found.append(f"unexpected environment variables: {listed}")
    if set(seen["users"]) != {spec.uid}:
        found.append("the user of the zone is not the expected one")
    raised = [seen["status"][name] for name in ("CapPrm", "CapEff", "CapAmb")]
    if any(int(value, 16) for value in raised) or seen["becomes_root"]:
        found.append("the user of the zone has privileges")
    if seen["status"]["NoNewPrivs"] != "1":
        found.append("a program of the zone can gain privileges")
    if len(seen["processes"]) != 1:
        found.append("the zone sees processes that are not its own")
    if seen["core_limit"] != 1:
        found.append("a crash in the zone can start a program of the machine")
    return found + _judge_mounts(spec, seen["mounts"])


def _judge_mounts(spec: ZoneSpec, mounts: Sequence[Mapping[str, str]]) -> list[str]:
    expected = {"/": False, "/proc": True, "/dev/shm": True}  # noqa: S108 - the zone's own
    expected |= {f"/dev/{name}": True for name in DEVICES}
    expected |= {bind.target: bind.writable for bind in spec.binds}
    seen = {mount["target"]: "rw" in mount["options"].split(",") for mount in mounts}
    found = []
    if len(seen) != len(mounts):
        found.append("something is mounted twice in the zone")
    for target in sorted(expected.keys() | seen.keys()):
        if target not in seen:
            found.append(f"{target} is not mounted")
        elif target not in expected:
            found.append(f"{target} should not be mounted")
        elif seen[target] and not expected[target]:
            found.append(f"{target} can be changed")
    if any("nosuid" not in mount["options"].split(",") for mount in mounts):
        found.append("a mount accepts programs that change the user")
    personal = [re.escape(str(home)) for home in homes()]
    if any(re.match(rf"({'|'.join(personal)})(/|$)", mount["source"]) for mount in mounts):
        found.append("the zone sees a personal folder")
    return found


def _limits(spec: ZoneSpec, zone: Zone, disk: tuple[str, int]) -> list[str]:
    """Each limit is passed on purpose. What went over it has to stop, and nothing else."""
    found = []
    folder, size = disk
    limit = spec.limits

    filled = zone.run([PYTHON, "-I", "-c", _DISK.format(folder=folder, over=2 * size)], timeout=60)
    if not filled.output.strip() or int(filled.output) > size:
        found.append("the limit of disk is not respected")
    zone.run(["/bin/rm", "-f", f"{folder}/fill"], timeout=10)

    forked = zone.run([PYTHON, "-I", "-c", _PROCESSES.format(over=2 * limit.processes)], timeout=60)
    if not forked.output.strip() or int(forked.output) >= limit.processes:
        found.append("the limit of processes is not respected")

    if zone.run([PYTHON, "-I", "-c", _MEMORY], timeout=60).code != -9:
        found.append("the limit of memory is not respected")

    if zone.run([PYTHON, "-I", "-c", "import time; time.sleep(30)"], timeout=0.3).code is not None:
        found.append("the limit of time is not respected")
    return found
