"""A server that answers like Ollama, with answers written by hand (plan, section 10.7).

The acceptance tests of the evaluator and the phase F0 run against it, so they need no model. It
follows the routes and fields of Ollama 0.40.25 that DocGen and the evaluator use.

As a program, it reads its answers from a file:

    python -m docgen_eval.fake_ollama --script answers.json [--port N | --socket PATH]

The file holds the models and, for each agent, the answers in the order they are given. The last
one of an agent repeats: an agent may be asked again after a correction.
"""

import argparse
import json
import signal
import sys
import threading
import time
from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from docgen_eval.calls import AGENT_SCHEMAS, sha256
from docgen_eval.httpd import LOOPBACK, Address, Client, ClientGoneError, LocalServer, RefusedError

NDJSON = "application/x-ndjson"
VERSION = "0.40.25"
MILLISECOND = 1_000_000
LEAVING = 0.1
"""Seconds that a model is still there after Ollama agreed to unload it."""


@dataclass(frozen=True)
class FakeModel:
    name: str = "fake:1b"
    digest: str = "f" * 64
    capabilities: tuple[str, ...] = ("completion",)
    thinking: Mapping[str, Any] | None = None
    """The controls of the reasoning, as ``/api/show`` gives them."""
    always_thinks: bool = False
    renderer: str | None = None
    """The template that is part of Ollama, for a model that does not use its own."""
    remote_host: str | None = None
    fits: bool = True
    """Whether there is memory for it."""
    load_seconds: float = 0.0
    modified: str = "2026-01-01T00:00:00Z"
    """When its name was last written."""
    weights: str | None = None
    """What is loaded stays there while these are the same, whatever else changed under the name.
    When nothing is said, each name and each digest has its own."""

    @property
    def file(self) -> str:
        return self.weights or f"{self.name}@{self.digest}"


@dataclass
class _Loaded:
    """A model in the memory, as it was when it was loaded. Its name may be of another one now."""

    model: FakeModel
    window: int
    leaves_at: float | None = None


@dataclass(frozen=True)
class FakeAnswer:
    text: str = ""
    thinking: str = ""
    cached_tokens: int | None = 0
    done_reason: str = "stop"
    delay: float = 0.0
    """Seconds before the first token, as a model that is reading a long prompt."""
    token_delay: float = 0.0
    end_delay: float = 0.0
    """Seconds between the last line and the end of the stream."""
    error: str | None = None
    """Answered in place of the text, with ``status``."""
    status: int = 200
    hang_up_after: int | None = None
    """Closes the connection after so many tokens, as a server that died."""


PLAIN = FakeAnswer(text="Apples grow in orchards.")
"""For a request that is of no agent, as the ones the evaluator makes to know the model."""

type Answers = Callable[[Mapping[str, Any]], FakeAnswer]
"""Receives the body of the request."""


@dataclass
class Received:
    """What reached the server, for the tests to compare with what the relay says it sent."""

    route: str
    sha256: str
    body: bytes = field(repr=False)


class Scripted:
    """Answers each agent with its own list, in order. The last answer repeats."""

    def __init__(self, answers: Mapping[str, Sequence[FakeAnswer]]) -> None:
        self._answers = {agent: list(given) for agent, given in answers.items()}
        self._given: dict[str, int] = {}
        self._lock = threading.Lock()

    def __call__(self, request: Mapping[str, Any]) -> FakeAnswer:
        if "format" not in request:
            return PLAIN
        title = str(request["format"].get("title"))
        agent = AGENT_SCHEMAS.get(title, ("", False))[0]
        answers = self._answers.get(agent)
        if not answers:
            return FakeAnswer(error=f"no answer was written for {title}", status=500)
        with self._lock:
            position = self._given.get(agent, 0)
            self._given[agent] = position + 1
        return answers[min(position, len(answers) - 1)]


def read_script(text: str) -> tuple[list[FakeModel], Scripted]:
    """``{"models": [name…], "answers": {agent: [answer…]}}``. An answer is the JSON object the
    model would write, or ``{"raw": text}`` for one that is not JSON."""
    script = json.loads(text)
    answers = {
        agent: [
            FakeAnswer(text=given["raw"] if "raw" in given else json.dumps(given, indent=1))
            for given in listed
        ]
        for agent, listed in script["answers"].items()
    }
    return [FakeModel(name=name) for name in script["models"]], Scripted(answers)


class FakeOllama:
    def __init__(
        self,
        answers: Answers,
        models: Sequence[FakeModel] = (FakeModel(),),
        listen: Address = (LOOPBACK, 0),
    ) -> None:
        self.models = {model.name: model for model in models}
        self.received: list[Received] = []
        self.loads = 0
        self._loaded: dict[str, _Loaded] = {}
        """By the file of their weights, in the order that they were loaded."""
        self._answers = answers
        self._server = LocalServer(listen, self.serve)

    @property
    def address(self) -> tuple[str, int]:
        return LOOPBACK, self._server.port

    @property
    def url(self) -> str:
        return self._server.url

    def __enter__(self) -> "FakeOllama":
        self._server.start()
        return self

    def __exit__(self, *_: object) -> None:
        self._server.stop()

    @property
    def loaded(self) -> str | None:
        """The last one that was loaded, if it is still there."""
        return next((one["name"] for one in reversed(self._running())), None)

    def chats(self) -> list[Received]:
        return [received for received in self.received if received.route == "POST /api/chat"]

    def serve(self, client: Client) -> None:
        # As Ollama does, so that no page in a browser can reach it by a name of its own.
        if client.headers.get("Host", "").partition(":")[0] not in (LOOPBACK, "localhost"):
            client.answer_json(403, {"error": "not a local name"})
            return
        try:
            body = client.body()
            self.received.append(Received(client.route, sha256(body), body))
            request = json.loads(body) if body else {}
        except (RefusedError, ValueError):
            client.answer_json(400, {"error": "bad request"})
            return
        match client.route:
            case "GET /api/version":
                client.answer_json(200, {"version": VERSION})
            case "GET /api/tags":
                listed = [
                    {**_entry(model), "modified_at": model.modified}
                    for model in list(self.models.values())
                ]
                client.answer_json(200, {"models": listed})
            case "GET /api/ps":
                client.answer_json(200, {"models": self._running()})
            case "POST /api/show" | "POST /api/generate" | "POST /api/chat":
                model = self.models.get(str(request.get("model")))
                if model is None:
                    client.answer_json(404, {"error": "model not found"})
                elif client.route == "POST /api/show":
                    client.answer_json(200, _details(model))
                elif client.route == "POST /api/generate":
                    self._load_or_unload(client, model, request)
                else:
                    self._chat(client, model, request)
            case _:
                client.answer_json(404, {"error": "not found"})

    def _running(self) -> list[dict[str, Any]]:
        """What is loaded, with what it was when it was loaded."""
        now = time.monotonic()
        for file, one in list(self._loaded.items()):
            if one.leaves_at is not None and now > one.leaves_at:
                self._loaded.pop(file, None)
        return [
            {**_entry(one.model), "size_vram": 0, "context_length": one.window}
            for one in list(self._loaded.values())
        ]

    def _load(self, model: FakeModel, window: int) -> bool:
        """As Ollama does, it only looks at the weights and at the options."""
        there = self._loaded.get(model.file)
        if there and there.window == window:
            there.leaves_at = None  # who asks for a model that is leaving gets the same one
            return False
        time.sleep(model.load_seconds)
        self._loaded.pop(model.file, None)
        self._loaded[model.file] = _Loaded(model, window)
        self.loads += 1
        return True

    def _load_or_unload(self, client: Client, model: FakeModel, request: Mapping[str, Any]) -> None:
        """A request with no prompt loads the model, or unloads it when ``keep_alive`` is 0."""
        unload = request.get("keep_alive") == 0
        if not model.fits and not unload:
            error = "model requires more system memory (24.0 GiB) than is available (9.0 GiB)"
            client.answer_json(500, {"error": error})
            return
        if unload:
            # What the name is now or, if that is not loaded, all that had the name.
            there = self._loaded.get(model.file)
            named = [one for one in list(self._loaded.values()) if one.model.name == model.name]
            for one in [there] if there else named:
                one.leaves_at = time.monotonic() + LEAVING
        else:
            self._load(model, int((request.get("options") or {}).get("num_ctx", 4096)))
        answer = {"model": model.name, "response": "", "done": True}
        client.answer_json(200, {**answer, "done_reason": "unload" if unload else "load"})

    def _chat(self, client: Client, model: FakeModel, request: Mapping[str, Any]) -> None:
        if model.always_thinks and request.get("think") is False:
            client.answer_json(400, {"error": f"{model.name} cannot stop thinking"})
            return
        loaded = self._load(model, int((request.get("options") or {}).get("num_ctx", 4096)))
        answer = self._answers(request)
        time.sleep(answer.delay)
        if answer.error is not None:
            client.answer_json(answer.status, {"error": answer.error})
            return
        if request.get("stream") is False:
            message = {"role": "assistant", "content": answer.text}
            client.answer_json(200, {"model": model.name, "message": message, "done": True})
            return
        words = [("thinking", word) for word in _words(answer.thinking)]
        words += [("content", word) for word in _words(answer.text)]
        try:
            client.start_stream(200, NDJSON)
            for position, (kind, word) in enumerate(words):
                if position == answer.hang_up_after:
                    return
                time.sleep(answer.token_delay)
                message = {"role": "assistant", "content": "", kind: word}
                self._line(client, {"model": model.name, "message": message, "done": False})
            last = {
                "model": model.name,
                "message": {"role": "assistant", "content": ""},
                "done": True,
                "done_reason": answer.done_reason,
                "total_duration": 4 * MILLISECOND,
                "load_duration": (2 if loaded else 0) * MILLISECOND,
                "prompt_eval_count": sum(len(m["content"]) for m in request["messages"]) // 4,
                "prompt_eval_duration": MILLISECOND,
                "eval_count": len(words),
                "eval_duration": MILLISECOND,
            }
            if answer.cached_tokens is not None:
                last["prompt_eval_cached_count"] = answer.cached_tokens
            self._line(client, last)
            time.sleep(answer.end_delay)
            client.end_stream()
        except ClientGoneError:
            return

    @staticmethod
    def _line(client: Client, value: Mapping[str, Any]) -> None:
        client.write_stream(json.dumps(value).encode() + b"\n")


def _words(text: str) -> list[str]:
    """Pieces of a few characters, as tokens are."""
    return [text[start : start + 24] for start in range(0, len(text), 24)]


def _entry(model: FakeModel) -> dict[str, Any]:
    entry: dict[str, Any] = {
        "name": model.name,
        "model": model.name,
        "size": 1,
        "digest": model.digest,
        "details": {"family": "fake", "parameter_size": "1B", "quantization_level": "Q4_K_M"},
    }
    if model.remote_host is not None:
        entry["remote_host"] = model.remote_host
    return entry


def _details(model: FakeModel) -> dict[str, Any]:
    details: dict[str, Any] = {
        "license": "Apache License 2.0",
        "parameters": "temperature 0.7",
        "template": "{{ .Prompt }}",
        "modelfile": "FROM fake\nTEMPLATE {{ .Prompt }}\n"
        + (f"RENDERER {model.renderer}\n" if model.renderer else ""),
        "details": _entry(model)["details"],
        "model_info": {"fake.context_length": 32768},
        "capabilities": list(model.capabilities),
    }
    if model.thinking is not None:
        details["thinking"] = dict(model.thinking)
    if model.remote_host is not None:
        details["remote_host"] = model.remote_host
    return details


def serve(answers: Answers, models: Sequence[FakeModel], listen: Address) -> int:
    """Until somebody ends the process."""
    ended = threading.Event()
    for name in (signal.SIGTERM, signal.SIGINT):
        signal.signal(name, lambda *_: ended.set())
    with FakeOllama(answers, models, listen) as server:
        print("ready" if isinstance(listen, Path) else server.url, flush=True)
        ended.wait()
    return 0


def main(arguments: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="fake_ollama")
    parser.add_argument("--script", type=Path, required=True)
    where = parser.add_mutually_exclusive_group()
    where.add_argument("--port", type=int, default=0)
    where.add_argument("--socket", type=Path)
    options = parser.parse_args(arguments)
    models, answers = read_script(options.script.read_text(encoding="utf-8"))
    return serve(answers, models, options.socket or (LOOPBACK, options.port))


if __name__ == "__main__":
    sys.exit(main())
