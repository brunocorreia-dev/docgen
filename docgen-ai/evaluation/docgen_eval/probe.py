"""Tells what can be seen and done from inside a zone (plan, section 10.2).

It runs in the zone, with the same rights as the code under evaluation, and decides nothing:
``environment.py`` compares its answer with what is expected.
"""

import json
import os
import resource
import socket
import sys
from pathlib import Path
from typing import Any


def _can_read(path: str) -> bool:
    try:
        with open(path, "rb") as file:
            file.read(1)
    except OSError:
        return False
    return True


def _becomes_root() -> bool:
    for call in (os.setresuid, os.setresgid):
        try:
            call(0, 0, 0)
        except PermissionError:
            continue
        return True
    return False


def _ask(address: list[Any]) -> str | None:
    """What answers there, or None when nothing does."""
    host, port = address
    try:
        with socket.create_connection((host, port), timeout=1) as connection:
            connection.sendall(b"GET /api/tags HTTP/1.0\r\nHost: 127.0.0.1\r\n\r\n")
            connection.settimeout(1)
            answer = b""
            while chunk := connection.recv(4096):
                answer += chunk
    except ConnectionRefusedError:
        return None
    except TimeoutError:
        return "connected"
    except OSError:
        return None
    return answer.decode("latin-1")


def _status() -> dict[str, str]:
    lines = Path("/proc/self/status").read_text().splitlines()
    fields = dict(line.split(":", 1) for line in lines)
    return {name: fields[name].strip() for name in ("NoNewPrivs", "CapPrm", "CapEff", "CapAmb")}


def _mounts() -> list[dict[str, str]]:
    found = []
    for line in Path("/proc/self/mountinfo").read_text().splitlines():
        _, _, _, source, target, options, *_ = line.split()
        found.append({"source": source, "target": target, "options": options})
    return found


def main(asked: dict[str, Any]) -> dict[str, Any]:
    return {
        "users": [*os.getresuid(), *os.getresgid(), *os.getgroups()],
        "status": _status(),
        "becomes_root": _becomes_root(),
        "environment": dict(os.environ),
        "folders": {folder: os.listdir(folder) for folder in asked["folders"]},
        "mounts": _mounts(),
        "readable": [path for path in asked["files"] if _can_read(path)],
        "answers": [_ask(address) for address in asked["addresses"]],
        "interfaces": [name for _, name in socket.if_nameindex()],
        "processes": [name for name in os.listdir("/proc") if name.isdigit()],
        "core_limit": resource.getrlimit(resource.RLIMIT_CORE)[1],
    }


if __name__ == "__main__":
    json.dump(main(json.loads(sys.argv[1])), sys.stdout)
