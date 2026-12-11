"""Runs the engine with an audit hook that refuses any connection outside loopback.

Usage: ``python no_egress_guard.py [engine arguments]``. Every ``socket.connect`` and
``socket.getaddrinfo`` the engine makes goes through the hook (asyncio and httpx included). A
destination outside loopback is refused before any packet leaves, and reported on stderr as a line
starting with ``EGRESS-VIOLATION``, so the test can fail on it even if the engine handles the error.
"""

import ipaddress
import runpy
import socket
import sys
from typing import Any

VIOLATION = "EGRESS-VIOLATION"
LOOPBACK_NAMES = {"localhost", "localhost.", "ip6-localhost"}


def _is_loopback_host(host: object) -> bool:
    if host is None:
        return True  # getaddrinfo(None, ...) resolves the local wildcard, used for binding
    if isinstance(host, bytes):
        host = host.decode("ascii", "replace")
    if not isinstance(host, str):
        return False
    if host.lower() in LOOPBACK_NAMES:
        return True
    try:
        return ipaddress.ip_address(host.split("%", 1)[0]).is_loopback
    except ValueError:
        return False


def _refuse(event: str, destination: object) -> None:
    sys.stderr.write(f"{VIOLATION} {event} {destination!r}\n")
    sys.stderr.flush()
    raise PermissionError(f"network access outside loopback refused: {destination!r}")


def _hook(event: str, args: tuple[Any, ...]) -> None:
    if event == "socket.connect":
        sock, address = args[0], args[1]
        inet = getattr(sock, "family", None) in (socket.AF_INET, socket.AF_INET6)
        if inet and not _is_loopback_host(address[0]):
            _refuse(event, address)
    elif event == "socket.getaddrinfo":
        if not _is_loopback_host(args[0]):
            _refuse(event, args[0])
    elif event in ("socket.sendto", "socket.sendmsg"):
        address = args[1] if len(args) > 1 else None
        if isinstance(address, tuple) and not _is_loopback_host(address[0]):
            _refuse(event, address)


def main() -> None:
    sys.addaudithook(_hook)
    sys.argv = ["docgen_ai", *sys.argv[1:]]
    runpy.run_module("docgen_ai", run_name="__main__", alter_sys=True)


if __name__ == "__main__":
    main()
