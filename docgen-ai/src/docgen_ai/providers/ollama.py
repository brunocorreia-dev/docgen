"""Provider backed by a local Ollama, reached only on loopback (ADR 0005, D-23).

Routes used (Ollama HTTP API): ``GET /api/version``, ``GET /api/tags``, ``POST /api/show``,
``DELETE /api/delete``, ``POST /api/pull`` and ``POST /api/chat``, the last two streaming NDJSON.
The HTTP client ignores proxy variables (``trust_env=False``) and never follows redirects, so a
request cannot leave the loopback address it was given.
"""

import json
import logging
from collections.abc import AsyncIterator, Mapping, Sequence
from typing import Any
from urllib.parse import urlsplit

import httpx2

from docgen_ai.contract import ModelDetails, ModelInfo, ProviderStatus
from docgen_ai.providers.base import (
    ChatChunk,
    ChatOptions,
    Completion,
    Message,
    ModelNotFoundError,
    ProviderError,
    ProviderTimeoutError,
    ProviderUnavailableError,
    PullProgress,
)

log = logging.getLogger(__name__)

NAME = "ollama"
LOOPBACK_HOSTS = frozenset({"127.0.0.1", "localhost", "::1"})
STATUS_TIMEOUT = httpx2.Timeout(2.0)
# Below the Java application's request timeout (engine.request-timeout, 10 s): a slow Ollama is
# reported by the engine as TIMEOUT before the Java side gives up on the engine itself.
REQUEST_TIMEOUT = httpx2.Timeout(8.0, connect=2.0)
# Loading a large model can take minutes before the first token; the pipelines send heartbeats
# meanwhile, and cancellation closes the connection, so the read limit is generous.
STREAM_TIMEOUT = httpx2.Timeout(connect=2.0, read=600.0, write=30.0, pool=5.0)
MAX_ERROR_MESSAGE = 300
LICENSE_EXCERPT = 2000


def require_loopback(base_url: str) -> str:
    """``base_url`` without a trailing slash; refuses anything but plain HTTP on loopback."""
    parts = urlsplit(base_url)
    if parts.scheme != "http" or parts.hostname not in LOOPBACK_HOSTS:
        raise ValueError("Ollama must be reached over http on a loopback address (D-23)")
    if parts.username or parts.password or parts.query or parts.fragment:
        raise ValueError("Ollama address must not carry credentials, query or fragment")
    if parts.path not in ("", "/"):
        raise ValueError("Ollama address must not have a path")
    return base_url.rstrip("/")


def _nanos_to_ms(value: object) -> float | None:
    if isinstance(value, int | float) and not isinstance(value, bool) and value >= 0:
        return value / 1_000_000
    return None


def _count(value: object) -> int | None:
    if isinstance(value, int) and not isinstance(value, bool) and value >= 0:
        return value
    return None


def _short(text: str) -> str:
    """Provider messages are shown to the user; they are cut, never trusted to be short."""
    text = " ".join(text.split())
    return text if len(text) <= MAX_ERROR_MESSAGE else text[: MAX_ERROR_MESSAGE - 1] + "…"


def _ollama_error(body: bytes) -> str:
    try:
        decoded = json.loads(body)
    except ValueError:
        return "unexpected answer from Ollama"
    if isinstance(decoded, dict) and isinstance(decoded.get("error"), str):
        return _short(decoded["error"])
    return "unexpected answer from Ollama"


def _not_found(message: str) -> bool:
    lowered = message.lower()
    return "not found" in lowered or "does not exist" in lowered


class OllamaProvider:
    def __init__(self, base_url: str, transport: httpx2.AsyncBaseTransport | None = None) -> None:
        self._base_url = require_loopback(base_url)
        self._address = urlsplit(self._base_url).netloc
        self._client = httpx2.AsyncClient(
            base_url=self._base_url,
            transport=transport,
            trust_env=False,
            follow_redirects=False,
            timeout=REQUEST_TIMEOUT,
        )

    @property
    def name(self) -> str:
        return NAME

    async def aclose(self) -> None:
        await self._client.aclose()

    # ---------- status and models ----------

    async def status(self) -> ProviderStatus:
        try:
            response = await self._client.get("/api/version", timeout=STATUS_TIMEOUT)
        except httpx2.TimeoutException:
            return ProviderStatus(status="unavailable", detail=f"no answer at {self._address}")
        except httpx2.TransportError:
            return ProviderStatus(status="unavailable", detail=f"not reachable at {self._address}")
        if response.status_code != 200:
            return ProviderStatus(
                status="unavailable", detail=f"HTTP {response.status_code} from {self._address}"
            )
        try:
            version = self._json(response).get("version")
        except ProviderError:
            # Something else answers on this port (not JSON): the provider is not usable, but the
            # engine itself is healthy, so /v1/health reports it instead of failing.
            return ProviderStatus(
                status="unavailable", detail=f"unexpected answer from {self._address}"
            )
        return ProviderStatus(
            status="available", version=version if isinstance(version, str) else None
        )

    async def list_models(self) -> list[ModelInfo]:
        response = await self._request("GET", "/api/tags")
        models = self._json(response).get("models")
        if not isinstance(models, list):
            raise ProviderError("unexpected answer from Ollama")
        found: list[ModelInfo] = []
        for entry in models:
            if not isinstance(entry, dict):
                continue
            details = _mapping(entry.get("details"))
            try:
                found.append(
                    ModelInfo(
                        name=entry.get("name") or entry.get("model"),
                        size_bytes=entry.get("size", 0),
                        modified_at=_text(entry.get("modified_at")),
                        digest=_text(entry.get("digest")),
                        family=_text(details.get("family")),
                        parameter_size=_text(details.get("parameter_size")),
                        quantization=_text(details.get("quantization_level")),
                    )
                )
            except ValueError:
                log.warning("skipping a model entry from Ollama that breaks the contract")
        return found

    async def model_details(self, name: str) -> ModelDetails:
        response = await self._request("POST", "/api/show", json={"model": name})
        body = self._json(response)
        details = _mapping(body.get("details"))
        model_info = _mapping(body.get("model_info"))
        context_length = next(
            (
                value
                for key, value in model_info.items()
                if key.endswith(".context_length") and _count(value)
            ),
            None,
        )
        capabilities = body.get("capabilities")
        # Newer Ollama lists one entry per license in `licenses`; `license` is deprecated.
        licenses = body.get("licenses")
        first = licenses[0] if isinstance(licenses, list) and licenses else None
        license_text = _text(first) or _text(body.get("license"))
        return ModelDetails(
            name=name,
            family=_text(details.get("family")),
            parameter_size=_text(details.get("parameter_size")),
            quantization=_text(details.get("quantization_level")),
            context_length=context_length,
            capabilities=[c for c in capabilities if isinstance(c, str)]
            if isinstance(capabilities, list)
            else None,
            license_excerpt=license_text[:LICENSE_EXCERPT] if license_text else None,
        )

    async def delete_model(self, name: str) -> None:
        await self._request("DELETE", "/api/delete", json={"model": name})

    async def pull_model(self, name: str) -> AsyncIterator[PullProgress]:
        async for line in self._stream("/api/pull", {"model": name, "stream": True}):
            status = line.get("status")
            if not isinstance(status, str):
                continue
            yield PullProgress(
                status=_short(status),
                total=_count(line.get("total")),
                completed=_count(line.get("completed")),
            )

    # ---------- generation ----------

    async def chat(
        self,
        model: str,
        messages: Sequence[Message],
        options: ChatOptions,
        json_schema: Mapping[str, Any] | None = None,
    ) -> AsyncIterator[ChatChunk]:
        body: dict[str, Any] = {
            "model": model,
            "messages": [{"role": m.role, "content": m.content} for m in messages],
            "stream": True,
            "options": options.provider_options(),
        }
        if json_schema is not None:
            body["format"] = dict(json_schema)
        async for line in self._stream("/api/chat", body):
            message = line.get("message")
            text = message.get("content", "") if isinstance(message, dict) else ""
            text = text if isinstance(text, str) else ""
            if line.get("done") is True:
                yield ChatChunk(
                    text=text,
                    completion=Completion(
                        total_duration_ms=_nanos_to_ms(line.get("total_duration")),
                        load_duration_ms=_nanos_to_ms(line.get("load_duration")),
                        prompt_tokens=_count(line.get("prompt_eval_count")),
                        completion_tokens=_count(line.get("eval_count")),
                        generation_duration_ms=_nanos_to_ms(line.get("eval_duration")),
                    ),
                )
                return
            if text:
                yield ChatChunk(text=text)
        raise ProviderError("Ollama ended the answer without finishing it")

    # ---------- HTTP helpers ----------

    async def _request(
        self, method: str, path: str, json: Mapping[str, Any] | None = None
    ) -> httpx2.Response:
        try:
            response = await self._client.request(method, path, json=json)
        except httpx2.ConnectTimeout:
            # Nothing accepted the connection: on Windows a closed port looks like this.
            raise ProviderUnavailableError(f"Ollama is not reachable at {self._address}") from None
        except httpx2.TimeoutException:
            raise ProviderTimeoutError(
                f"Ollama did not answer in time at {self._address}"
            ) from None
        except httpx2.TransportError:
            raise ProviderUnavailableError(f"Ollama is not reachable at {self._address}") from None
        if response.status_code == 404:
            raise ModelNotFoundError(_ollama_error(response.content))
        if response.status_code != 200:
            raise ProviderError(_ollama_error(response.content))
        return response

    async def _stream(self, path: str, body: Mapping[str, Any]) -> AsyncIterator[dict[str, Any]]:
        try:
            async with self._client.stream(
                "POST", path, json=body, timeout=STREAM_TIMEOUT
            ) as response:
                if response.status_code != 200:
                    message = _ollama_error(await response.aread())
                    if response.status_code == 404 or _not_found(message):
                        raise ModelNotFoundError(message)
                    raise ProviderError(message)
                async for raw in response.aiter_lines():
                    if not raw.strip():
                        continue
                    try:
                        line = json.loads(raw)
                    except ValueError:
                        raise ProviderError("unexpected answer from Ollama") from None
                    if not isinstance(line, dict):
                        raise ProviderError("unexpected answer from Ollama")
                    error = line.get("error")
                    if isinstance(error, str):
                        message = _short(error)
                        if _not_found(message):
                            raise ModelNotFoundError(message)
                        raise ProviderError(message)
                    yield line
        except httpx2.ConnectTimeout:
            raise ProviderUnavailableError(f"Ollama is not reachable at {self._address}") from None
        except httpx2.TimeoutException:
            raise ProviderTimeoutError(
                f"Ollama did not answer in time at {self._address}"
            ) from None
        except httpx2.TransportError:
            raise ProviderUnavailableError(f"Ollama is not reachable at {self._address}") from None

    @staticmethod
    def _json(response: httpx2.Response) -> dict[str, Any]:
        try:
            decoded = response.json()
        except ValueError:
            raise ProviderError("unexpected answer from Ollama") from None
        if not isinstance(decoded, dict):
            raise ProviderError("unexpected answer from Ollama")
        return decoded


def _text(value: object) -> str | None:
    return value if isinstance(value, str) and value else None


def _mapping(value: object) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}
