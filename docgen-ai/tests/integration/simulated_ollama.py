"""A small HTTP server on loopback that answers like Ollama, for tests with real sockets."""

import json
import threading
from collections.abc import Iterator
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any

from docgen_ai.providers.base import ChatOptions, Message
from docgen_ai.providers.fake import ChatCall, default_reply, split_tokens

MODEL = "simulated:1b"


class _Handler(BaseHTTPRequestHandler):
    server: "SimulatedOllama"

    def log_message(self, format: str, *args: Any) -> None:
        pass

    def _json(self, status: int, body: dict[str, Any]) -> None:
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _body(self) -> dict[str, Any]:
        length = int(self.headers.get("Content-Length", "0"))
        decoded = json.loads(self.rfile.read(length) or b"{}")
        return decoded if isinstance(decoded, dict) else {}

    def _ndjson(self, lines: list[dict[str, Any]]) -> None:
        self.send_response(200)
        self.send_header("Content-Type", "application/x-ndjson")
        self.end_headers()
        for line in lines:
            self.wfile.write(json.dumps(line).encode() + b"\n")
            self.wfile.flush()

    def do_GET(self) -> None:
        self.server.paths.append(self.path)
        if self.path == "/api/version":
            self._json(200, {"version": "0.0.0-simulated"})
        elif self.path == "/api/tags":
            self._json(200, {"models": [{"name": MODEL, "size": 1, "digest": "0" * 12}]})
        else:
            self._json(404, {"error": "not found"})

    def do_POST(self) -> None:
        self.server.paths.append(self.path)
        body = self._body()
        if self.path == "/api/show":
            self._json(200, {"details": {"family": "simulated"}, "capabilities": ["completion"]})
        elif self.path == "/api/pull":
            self._ndjson([{"status": "pulling manifest"}, {"status": "success"}])
        elif self.path == "/api/chat":
            call = ChatCall(
                model=str(body.get("model")),
                messages=tuple(
                    Message(role=m["role"], content=m["content"]) for m in body.get("messages", [])
                ),
                options=ChatOptions(),
                json_schema=body.get("format") if isinstance(body.get("format"), dict) else None,
            )
            reply = default_reply(call)
            lines: list[dict[str, Any]] = [
                {"message": {"role": "assistant", "content": token}, "done": False}
                for token in split_tokens(reply)
            ]
            lines.append(
                {
                    "message": {"role": "assistant", "content": ""},
                    "done": True,
                    "done_reason": "stop",
                    "total_duration": 1_000_000,
                    "prompt_eval_count": 1,
                    "eval_count": len(lines),
                    "eval_duration": 1_000_000,
                }
            )
            self._ndjson(lines)
        else:
            self._json(404, {"error": "not found"})


class SimulatedOllama(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self) -> None:
        super().__init__(("127.0.0.1", 0), _Handler)
        self.paths: list[str] = []

    @property
    def url(self) -> str:
        return f"http://127.0.0.1:{self.server_address[1]}"


@contextmanager
def simulated_ollama() -> Iterator[SimulatedOllama]:
    server = SimulatedOllama()
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield server
    finally:
        server.shutdown()
        server.server_close()
