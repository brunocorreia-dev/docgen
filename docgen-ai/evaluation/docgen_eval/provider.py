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
LOOK_SECONDS = 10.0
"""To say which models there are. It takes milliseconds, unless another one is being loaded."""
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


DIGEST = re.compile(r"(?:sha256:)?([0-9a-f]{64})")


class ProviderError(OSError):
    """Ollama did not answer as it always does."""


class IncompleteError(ProviderError):
    """It answered, and without something that it always says. What is not there is not known, so
    it is neither the same as before nor another thing."""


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
class Named:
    """The model that a name is of."""

    digest: str
    """Of its manifest: the weights, the template and the parameters that it brings."""
    modified: str
    """When the name was last written, even if it was with the same model."""


@dataclass(frozen=True)
class Provider:
    address: Address
    environment: Mapping[str, str] = field(default_factory=lambda: dict(ENVIRONMENT))
    simulated: bool = False
    """The fake one says the version of the real one, and its results are never those of a model."""

    def ask(
        self, route: str, body: Mapping[str, Any] | None = None, seconds: float = LOAD_SECONDS
    ) -> tuple[int, Any]:
        method, path = route.split(" ")
        try:
            connection = connect(self.address, seconds)
            try:
                data = None if body is None else json.dumps(body).encode()
                connection.request(method, path, body=data, headers={"Content-Type": JSON_TYPE})
                response = connection.getresponse()
                return response.status, json.loads(response.read())
            finally:
                connection.close()
        except (OSError, http.client.HTTPException, ValueError) as error:
            raise ProviderError(f"{path}: {type(error).__name__}") from error

    def _expect(
        self, route: str, body: Mapping[str, Any] | None = None, seconds: float = LOAD_SECONDS
    ) -> Any:
        status, answer = self.ask(route, body, seconds)
        if status != 200:
            raise ProviderError(f"{route} answered {status}")
        return answer

    def _models(self, route: str, seconds: float = LOAD_SECONDS) -> list[dict[str, Any]]:
        """One of its two lists of models, if every line of it says which model it is about."""
        match self._expect(route, seconds=seconds):
            case {"models": [*models]} if all(map(_has_name, models)):
                return models
        raise IncompleteError(f"{route}: it is not a list of models")

    def version(self) -> str:
        return str(self._expect("GET /api/version")["version"])

    def describe(self, model: str) -> dict[str, Any]:
        """What identifies the model and what it brings with it."""
        entry = self._entry(model)
        shown = self._expect("POST /api/show", {"model": model})
        if self._entry(model) != entry:
            raise ProviderError(f"{model} changed while it was described")
        if any(name.startswith("remote_") for name in (*entry, *shown)):
            raise RemoteModelError(model)
        details = entry.get("details") or {}
        license_text = str(shown.get("license") or "").strip()
        renderer = re.search(r"^RENDERER (\S+)", str(shown.get("modelfile") or ""), re.MULTILINE)
        return {
            "name": model,
            "digest": _digest(entry),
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
        for found in self._models("GET /api/tags"):
            if found["name"] == model:
                return found
        raise ProviderError(f"{model} is not there")

    def named(self, model: str) -> Named | None:
        """The model that has this name now. None if the list does not have the name: it may have
        been removed, and Ollama also leaves out one that it could not read."""
        for found in self._models("GET /api/tags", LOOK_SECONDS):
            if found["name"] == model:
                modified = found.get("modified_at")
                if not modified or not isinstance(modified, str):
                    raise IncompleteError(f"{model}: nobody said when its name was written")
                return Named(_digest(found), modified)
        return None

    def loaded(self, model: str) -> list[str]:
        """The digest of each one that is in the memory with this name. It is what the model was
        when it was loaded, and the name may be of another one since then."""
        there = self._models("GET /api/ps", LOOK_SECONDS)
        return [_digest(found) for found in there if found["name"] == model]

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
        running = self._models("GET /api/ps")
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
            running = {found["name"]: found for found in self._models("GET /api/ps")}
            window: int | None = running.get(model, {}).get("context_length")
            return window
        return None

    def unload(self) -> None:
        """Returns when no model is there. Ollama says yes at once and ends the model later: until
        then a new request would get the old one, with what it has in its cache."""
        for found in self._models("GET /api/ps"):
            request = {"model": found["name"], "stream": False, "keep_alive": 0}
            self._expect("POST /api/generate", request)
        limit = time.monotonic() + UNLOAD_SECONDS
        while self._models("GET /api/ps"):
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


def _has_name(found: Any) -> bool:
    return isinstance(found, dict) and isinstance(found.get("name"), str) and bool(found["name"])


def _digest(found: Mapping[str, Any]) -> str:
    """The whole of it. A part of a hash, as nothing at all, does not say which model it is."""
    if whole := DIGEST.fullmatch(str(found.get("digest"))):
        return whole[1]
    raise IncompleteError(f"{found['name']}: nobody said which model it is")


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode()).hexdigest()
