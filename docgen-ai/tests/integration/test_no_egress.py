"""No traffic leaves the machine (Phase 05, acceptance criterion 3; principles P1 and P2).

The real engine process runs under an audit hook that refuses, and reports, any connection or name
lookup outside loopback. It then talks to a simulated Ollama over real loopback sockets through
every route of contract 1.2. A packaged engine cannot be wrapped by the hook, so these tests run
against the source engine only.
"""

import os
import secrets
import subprocess
import sys
import uuid
from collections.abc import Iterator
from pathlib import Path

import pytest

from tests.integration.engine_process import Engine
from tests.integration.no_egress_guard import VIOLATION
from tests.integration.simulated_ollama import MODEL, SimulatedOllama, simulated_ollama

GUARD = Path(__file__).with_name("no_egress_guard.py")
ROOT = Path(__file__).resolve().parents[2]

pytestmark = pytest.mark.skipif(
    bool(os.environ.get("DOCGEN_ENGINE_COMMAND")),
    reason="the audit hook wraps the source engine, not a packaged one",
)

CONTEXT = {
    "files": [
        {"path": "pom.xml", "content": "<project><artifactId>sample</artifactId></project>"},
        {"path": "src/App.java", "content": "class App {}\n"},
    ]
}


def guarded_command() -> list[str]:
    return [sys.executable, str(GUARD)]


@pytest.fixture
def guarded_engine() -> Iterator[tuple[Engine, SimulatedOllama]]:
    with simulated_ollama() as ollama:
        engine = Engine(command=guarded_command())
        try:
            ready = engine.handshake(secrets.token_hex(32), ollama_url=ollama.url)
            assert ready["event"] == "ready", engine.output()
            yield engine, ollama
        finally:
            engine.stop()


def run_pipeline(engine: Engine, path: str, body: dict[str, object]) -> dict[str, object]:
    with engine.stream(path, {"operation_id": str(uuid.uuid4()), **body}) as events:
        received = list(events)
    last = received[-1]
    assert last["type"] == "result", last
    return last


def test_every_route_works_over_loopback_only(
    guarded_engine: tuple[Engine, SimulatedOllama],
) -> None:
    engine, ollama = guarded_engine

    status, _, health = engine.request("GET", "/v1/health")
    assert status == 200
    assert health["providers"]["ollama"]["status"] == "available"
    assert engine.request("GET", "/v1/models")[0] == 200
    assert engine.request("POST", "/v1/models/details", {"name": MODEL})[0] == 200
    run_pipeline(engine, "/v1/models/pull", {"name": MODEL})
    run_pipeline(engine, "/v1/pipelines/inference-test", {"model": MODEL})
    run_pipeline(
        engine,
        "/v1/pipelines/code-analysis",
        {"model": MODEL, "project_name": "sample", "context": CONTEXT},
    )
    for kind in ("readme", "architecture"):
        run_pipeline(
            engine,
            "/v1/pipelines/documents",
            {"model": MODEL, "kind": kind, "project_name": "sample", "context": CONTEXT},
        )
    run_pipeline(
        engine,
        "/v1/pipelines/chat",
        {"model": MODEL, "messages": [{"role": "user", "content": "hi"}], "context": CONTEXT},
    )
    engine.stop()

    assert VIOLATION.encode() not in b"".join(engine.stderr_lines)
    assert {"/api/version", "/api/tags", "/api/show", "/api/pull", "/api/chat"} <= set(ollama.paths)


def test_the_guard_refuses_a_connection_outside_loopback() -> None:
    # The control: proves the hook catches what the test above relies on it to catch. 192.0.2.1
    # is TEST-NET-1 (RFC 5737), never routed; the hook refuses before any packet is sent.
    script = (
        "import runpy, socket, sys;"
        f"sys.path.insert(0, {str(GUARD.parent)!r});"
        "import no_egress_guard as g; sys.addaudithook(g._hook);"
        "s = socket.socket(); s.settimeout(1)\n"
        "try:\n    s.connect(('192.0.2.1', 80))\n"
        "except PermissionError:\n    sys.exit(0)\n"
        "sys.exit(1)"
    )
    result = subprocess.run(
        [sys.executable, "-c", script], capture_output=True, timeout=30, cwd=ROOT, check=False
    )

    assert result.returncode == 0, result.stderr
    assert VIOLATION.encode() in result.stderr
