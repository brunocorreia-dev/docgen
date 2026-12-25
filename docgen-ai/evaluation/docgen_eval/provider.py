"""Ollama as the evaluator uses it: which model is there, and what is in force (plan, 7.3 and 9.2).

The evaluator loads the model again for each execution and reads what Ollama says of it. It never
downloads or deletes one.
"""

import contextlib
import hashlib
import http.client
import json
import re
import time
from collections.abc import Mapping
from dataclasses import dataclass, field
from typing import Any

from docgen_eval.httpd import JSON_TYPE, Address, connect
from docgen_eval.relay import error_kind

LOAD_SECONDS = 900.0
"""A model of 30B is read from the disk in minutes."""
UNLOAD_SECONDS = 120.0
"""Without a video card, a model may take this long to notice that nobody wants its answer."""
ENVIRONMENT = {"OLLAMA_KV_CACHE_DISK_SIZE": "0"}
"""The variables of Ollama that change what it does. Everything else is at its default."""

SAME_REQUEST: Mapping[str, Any] = {
    "stream": False,
    "messages": [
        {
            "role": "user",
            "content": "List ten different fruits and say, in one sentence each, where they grow.",
        }
    ],
    "options": {"temperature": 0, "seed": 7, "num_predict": 200},
}


class ProviderError(OSError):
    """Ollama did not answer as it always does."""


class NotLoadedError(Exception):
    """Ollama answers and says that it cannot load this model. The words are published."""


OUT_OF_MEMORY = "hardware: out of memory"
NOT_LOADED = "hardware: the model does not load"


class RemoteModelError(Exception):
    """The model runs on the server of somebody else: the inference would leave the machine."""


@dataclass(frozen=True)
class Loaded:
    """What Ollama says is in force, once the model is loaded."""

    window: int | None
    bytes: int
    """Of the model with its context, wherever it is."""
    video_bytes: int
    """The part of it in the memory of a video card."""
    load_ms: float
    """Until Ollama answered that it is loaded. It does not say how long that took."""


@dataclass(frozen=True)
class Provider:
    address: Address
    environment: Mapping[str, str] = field(default_factory=lambda: dict(ENVIRONMENT))
    simulated: bool = False
    """The fake one says the version of the real one, and its results are never those of a model."""

    def ask(self, route: str, body: Mapping[str, Any] | None = None) -> tuple[int, Any]:
        method, path = route.split(" ")
        try:
            connection = connect(self.address, LOAD_SECONDS)
            try:
                data = None if body is None else json.dumps(body).encode()
                connection.request(method, path, body=data, headers={"Content-Type": JSON_TYPE})
                response = connection.getresponse()
                return response.status, json.loads(response.read())
            finally:
                connection.close()
        except (OSError, http.client.HTTPException, ValueError) as error:
            raise ProviderError(f"{path}: {type(error).__name__}") from error

    def _expect(self, route: str, body: Mapping[str, Any] | None = None) -> Any:
        status, answer = self.ask(route, body)
        if status != 200:
            raise ProviderError(f"{route} answered {status}")
        return answer

    def version(self) -> str:
        return str(self._expect("GET /api/version")["version"])

    def describe(self, model: str) -> dict[str, Any]:
        """What identifies the model and what it brings with it."""
        entry = self._entry(model)
        shown = self._expect("POST /api/show", {"model": model})
        if any(name.startswith("remote_") for name in (*entry, *shown)):
            raise RemoteModelError(model)
        details = entry.get("details") or {}
        license_text = str(shown.get("license") or "").strip()
        renderer = re.search(r"^RENDERER (\S+)", str(shown.get("modelfile") or ""), re.MULTILINE)
        return {
            "name": model,
            "digest": entry["digest"],
            "bytes": entry.get("size"),
            "family": details.get("family"),
            "parameterSize": details.get("parameter_size"),
            "quantization": details.get("quantization_level"),
            "template": _sha256(str(shown.get("template") or "")),
            "templateFrom": f"ollama: {renderer[1]}" if renderer else "model",
            "license": license_text.partition("\n")[0][:120] or None,
            "licenseSha256": _sha256(license_text),
            "parameters": sorted(
                re.sub(r"\s+", " ", line.strip())
                for line in str(shown.get("parameters") or "").splitlines()
            ),
            "capabilities": sorted(shown.get("capabilities") or ()),
            "reasoning": shown.get("thinking"),
        }

    def _entry(self, model: str) -> dict[str, Any]:
        for found in self._expect("GET /api/tags")["models"]:
            if found["name"] == model:
                return dict(found)
        raise ProviderError(f"{model} is not there")

    def digest(self, model: str) -> str | None:
        """Of the model that has this name now, or None if nobody can say it any more."""
        with contextlib.suppress(ProviderError):
            return str(self._entry(model)["digest"])
        return None

    def renew(self, model: str, window: int) -> Loaded:
        """Loads the model again, so that no prompt of an earlier execution is in its cache."""
        self.unload()
        load = {"model": model, "stream": False, "options": {"num_ctx": window}}
        started = time.monotonic()
        status, answer = self.ask("POST /api/generate", load)
        seconds = time.monotonic() - started
        if status != 200:
            if error_kind(str(answer)) == "memory":
                raise NotLoadedError(OUT_OF_MEMORY)
            if status == 500:
                raise NotLoadedError(NOT_LOADED)
            # It is busy, or does not have the model: nothing that the model can be blamed for.
            raise ProviderError(f"the load of the model answered {status}")
        running = self._expect("GET /api/ps")["models"]
        if [found["name"] for found in running] != [model]:
            raise ProviderError("the model was not loaded alone")
        return Loaded(
            window=running[0].get("context_length"),
            bytes=int(running[0].get("size") or 0),
            video_bytes=int(running[0].get("size_vram") or 0),
            load_ms=round(seconds * 1000, 1),
        )

    def window(self, model: str) -> int | None:
        """The context window in force, or None if nobody can say it any more."""
        with contextlib.suppress(ProviderError):
            running = {found["name"]: found for found in self._expect("GET /api/ps")["models"]}
            window: int | None = running.get(model, {}).get("context_length")
            return window
        return None

    def unload(self) -> None:
        """Returns when no model is there. Ollama says yes at once and ends the model later: until
        then a new request would get the old one, with what it has in its cache."""
        for found in self._expect("GET /api/ps")["models"]:
            request = {"model": found["name"], "stream": False, "keep_alive": 0}
            self._expect("POST /api/generate", request)
        limit = time.monotonic() + UNLOAD_SECONDS
        while self._expect("GET /api/ps")["models"]:
            if time.monotonic() > limit:
                raise ProviderError("the model was not unloaded")
            time.sleep(0.05)

    def reasoning_can_be_disabled(self, model: str, window: int) -> bool:
        """Whether this model accepts a request without reasoning. Not all of them do."""
        options = {"num_ctx": window, "num_predict": 1}
        body = {**SAME_REQUEST, "model": model, "think": False, "options": options}
        status, _ = self.ask("POST /api/chat", body)
        if status not in (200, 400):
            raise ProviderError(f"a request without reasoning was answered {status}")
        return status == 200

    def repeats(self, model: str, window: int, *, disable_thinking: bool) -> bool:
        """Whether the same request with the same seed gives the same answer after a reload.

        Where it does not, no result of this model is shown as paired by seed (plan, 7.4).
        """
        body: dict[str, Any] = {**SAME_REQUEST, "model": model}
        body["options"] = {**SAME_REQUEST["options"], "num_ctx": window}
        if disable_thinking:
            body["think"] = False
        answers = []
        for _ in range(2):
            self.renew(model, window)
            answers.append(self._expect("POST /api/chat", body)["message"])
        return bool(answers[0] == answers[1])


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode()).hexdigest()
