"""Runs a real engine process and talks to it the way the Java application does.

The command comes from ``DOCGEN_ENGINE_COMMAND`` (a path to a packaged engine), or defaults to
``python -m docgen_ai`` with the interpreter running the tests.
"""

import contextlib
import http.client
import json
import os
import queue
import shlex
import subprocess
import sys
import threading
from collections.abc import Iterator
from typing import Any

STARTUP_SECONDS = 60
STOP_SECONDS = 15


def engine_command() -> list[str]:
    configured = os.environ.get("DOCGEN_ENGINE_COMMAND")
    if configured:
        return shlex.split(configured, posix=os.name != "nt")
    return [sys.executable, "-m", "docgen_ai"]


class Engine:
    def __init__(self, *arguments: str, command: list[str] | None = None) -> None:
        self.process = subprocess.Popen(
            [*(command or engine_command()), *arguments],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        self._stdout: queue.Queue[bytes] = queue.Queue()
        self.stdout_lines: list[bytes] = []
        self.stderr_lines: list[bytes] = []
        threading.Thread(target=self._pump_stdout, daemon=True).start()
        threading.Thread(target=self._pump_stderr, daemon=True).start()
        self.port = 0
        self.token = ""

    def _pump_stdout(self) -> None:
        assert self.process.stdout is not None
        for line in self.process.stdout:
            self.stdout_lines.append(line)
            self._stdout.put(line)

    def _pump_stderr(self) -> None:
        assert self.process.stderr is not None
        for line in self.process.stderr:
            self.stderr_lines.append(line)

    def send_stdin(self, data: bytes) -> None:
        assert self.process.stdin is not None
        self.process.stdin.write(data)
        self.process.stdin.flush()

    def first_line(self) -> dict[str, Any]:
        line = self._stdout.get(timeout=STARTUP_SECONDS)
        parsed: dict[str, Any] = json.loads(line)
        return parsed

    def handshake(self, token: str, ollama_url: str | None = None) -> dict[str, Any]:
        self.token = token
        line: dict[str, str] = {"token": token}
        if ollama_url is not None:
            line["ollama_url"] = ollama_url
        self.send_stdin(json.dumps(line).encode() + b"\n")
        ready = self.first_line()
        self.port = int(ready.get("port", 0))
        return ready

    def connection(self) -> http.client.HTTPConnection:
        return http.client.HTTPConnection("127.0.0.1", self.port, timeout=STARTUP_SECONDS)

    def request(
        self,
        method: str,
        path: str,
        body: dict[str, Any] | None = None,
        headers: dict[str, str] | None = None,
    ) -> tuple[int, dict[str, str], Any]:
        connection = self.connection()
        try:
            sent = {"Authorization": f"Bearer {self.token}"}
            if body is not None:
                sent["Content-Type"] = "application/json"
            sent.update(headers or {})
            payload = json.dumps(body).encode() if body is not None else None
            connection.request(method, path, body=payload, headers=sent)
            response = connection.getresponse()
            data = response.read()
            return response.status, dict(response.getheaders()), json.loads(data) if data else None
        finally:
            connection.close()

    @contextlib.contextmanager
    def stream(self, path: str, body: dict[str, Any]) -> Iterator[Iterator[dict[str, Any]]]:
        connection = self.connection()
        try:
            connection.request(
                "POST",
                path,
                body=json.dumps(body).encode(),
                headers={
                    "Authorization": f"Bearer {self.token}",
                    "Content-Type": "application/json",
                },
            )
            response = connection.getresponse()
            assert response.status == 200, response.read()

            def events() -> Iterator[dict[str, Any]]:
                while line := response.readline():
                    yield json.loads(line)

            yield events()
        finally:
            connection.close()

    def close_stdin(self) -> None:
        assert self.process.stdin is not None
        with contextlib.suppress(OSError):
            self.process.stdin.close()

    def wait(self, timeout: float = STOP_SECONDS) -> int:
        return self.process.wait(timeout=timeout)

    def stop(self) -> None:
        if self.process.poll() is None:
            self.close_stdin()
            try:
                self.process.wait(timeout=STOP_SECONDS)
            except subprocess.TimeoutExpired:
                self.process.kill()
                self.process.wait()

    def output(self) -> bytes:
        return b"".join(self.stdout_lines + self.stderr_lines)
