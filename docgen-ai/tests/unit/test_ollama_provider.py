"""OllamaProvider against a simulated Ollama (httpx2.MockTransport): no real server needed."""

import json
from collections.abc import Callable
from typing import Any

import httpx2
import pytest

from docgen_ai.contract import ErrorCode
from docgen_ai.providers.base import (
    ChatOptions,
    Message,
    ModelNotFoundError,
    ProviderError,
    ProviderTimeoutError,
    ProviderUnavailableError,
)
from docgen_ai.providers.ollama import OllamaProvider, require_loopback

pytestmark = pytest.mark.anyio

Handler = Callable[[httpx2.Request], httpx2.Response]


def provider(handler: Handler) -> OllamaProvider:
    return OllamaProvider("http://127.0.0.1:11434", transport=httpx2.MockTransport(handler))


def ndjson(*lines: dict[str, Any]) -> bytes:
    return "".join(json.dumps(line) + "\n" for line in lines).encode()


@pytest.mark.parametrize(
    "url",
    [
        "http://192.168.1.20:11434",
        "http://example.com:11434",
        "https://127.0.0.1:11434",
        "http://user:pw@127.0.0.1:11434",
        "http://127.0.0.1:11434/api",
        "http://127.0.0.1:11434?x=1",
        "file:///etc/passwd",
    ],
)
def test_refuses_anything_but_loopback_http(url: str) -> None:
    with pytest.raises(ValueError, match="Ollama"):
        require_loopback(url)


@pytest.mark.parametrize(
    "url", ["http://127.0.0.1:11434", "http://localhost:11434/", "http://[::1]:11434"]
)
def test_accepts_loopback_addresses(url: str) -> None:
    assert require_loopback(url) == url.rstrip("/")


async def test_ignores_proxy_variables(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("HTTP_PROXY", "http://proxy.invalid:3128")
    monkeypatch.setenv("ALL_PROXY", "http://proxy.invalid:3128")
    ollama = OllamaProvider("http://127.0.0.1:11434")

    assert ollama._client._trust_env is False
    await ollama.aclose()


async def test_status_reports_the_version() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        assert request.url.path == "/api/version"
        return httpx2.Response(200, json={"version": "0.13.5"})

    status = await provider(handler).status()

    assert (status.status, status.version) == ("available", "0.13.5")


async def test_status_is_unavailable_when_something_else_answers() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(200, text="<html>not ollama</html>")

    status = await provider(handler).status()

    assert status.status == "unavailable"
    assert status.detail == "unexpected answer from 127.0.0.1:11434"


async def test_chat_sends_the_output_limit_to_ollama() -> None:
    bodies: list[object] = []

    def handler(request: httpx2.Request) -> httpx2.Response:
        bodies.append(json.loads(request.content))
        return httpx2.Response(200, content=ndjson({"message": {"content": ""}, "done": True}))

    [
        chunk
        async for chunk in provider(handler).chat(
            "m", [Message("user", "hi")], ChatOptions(num_ctx=4096, num_predict=100)
        )
    ]

    assert bodies[0]["options"] == {"num_ctx": 4096, "num_predict": 100}  # type: ignore[index]


async def test_status_is_unavailable_when_nothing_listens() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        raise httpx2.ConnectError("connection refused", request=request)

    status = await provider(handler).status()

    assert status.status == "unavailable"
    assert status.detail == "not reachable at 127.0.0.1:11434"


async def test_lists_models_with_their_details() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        assert request.url.path == "/api/tags"
        return httpx2.Response(
            200,
            json={
                "models": [
                    {
                        "name": "qwen2.5-coder:7b",
                        "size": 4683087332,
                        "modified_at": "2026-12-01T10:15:00Z",
                        "digest": "2b0496514337",
                        "details": {
                            "family": "qwen2",
                            "parameter_size": "7.6B",
                            "quantization_level": "Q4_K_M",
                        },
                    },
                    {"name": "bad name with spaces", "size": 1},
                ]
            },
        )

    models = await provider(handler).list_models()

    assert [m.model_dump(exclude_none=True) for m in models] == [
        {
            "name": "qwen2.5-coder:7b",
            "size_bytes": 4683087332,
            "modified_at": "2026-12-01T10:15:00Z",
            "digest": "2b0496514337",
            "family": "qwen2",
            "parameter_size": "7.6B",
            "quantization": "Q4_K_M",
        }
    ]


async def test_list_fails_with_provider_unavailable_when_unreachable() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        raise httpx2.ConnectError("refused", request=request)

    with pytest.raises(ProviderUnavailableError) as error:
        await provider(handler).list_models()
    assert error.value.code is ErrorCode.PROVIDER_UNAVAILABLE


async def test_a_connection_that_times_out_means_unavailable() -> None:
    # A closed port on Windows is not refused at once: the connection attempt times out.
    def handler(request: httpx2.Request) -> httpx2.Response:
        raise httpx2.ConnectTimeout("no answer", request=request)

    with pytest.raises(ProviderUnavailableError):
        await provider(handler).list_models()
    with pytest.raises(ProviderUnavailableError):
        async for _ in provider(handler).chat(
            "m", [Message(role="user", content="hi")], ChatOptions()
        ):
            pass


async def test_timeout_becomes_a_timeout_error() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        raise httpx2.ReadTimeout("slow", request=request)

    with pytest.raises(ProviderTimeoutError) as error:
        await provider(handler).list_models()
    assert error.value.code is ErrorCode.TIMEOUT


async def test_details_prefer_the_first_of_licenses() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(200, json={"license": "A\nB", "licenses": ["A", "B"]})

    details = await provider(handler).model_details("m")

    assert details.license_excerpt == "A"


async def test_details_read_context_length_capabilities_and_license() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        assert json.loads(request.content) == {"model": "qwen2.5-coder:7b"}
        return httpx2.Response(
            200,
            json={
                "license": "L" * 5000,
                "details": {"family": "qwen2", "parameter_size": "7.6B"},
                "model_info": {"qwen2.context_length": 32768, "qwen2.block_count": 28},
                "capabilities": ["completion", "tools"],
            },
        )

    details = await provider(handler).model_details("qwen2.5-coder:7b")

    assert details.context_length == 32768
    assert details.capabilities == ["completion", "tools"]
    assert details.license_excerpt == "L" * 2000


async def test_unknown_model_is_model_not_found() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(404, json={"error": "model 'x' not found"})

    with pytest.raises(ModelNotFoundError, match="not found"):
        await provider(handler).delete_model("x")


async def test_delete_sends_the_model_name() -> None:
    seen: list[tuple[str, Any]] = []

    def handler(request: httpx2.Request) -> httpx2.Response:
        seen.append((request.method, json.loads(request.content)))
        return httpx2.Response(200)

    await provider(handler).delete_model("llama3.2:1b")

    assert seen == [("DELETE", {"model": "llama3.2:1b"})]


async def test_pull_streams_progress() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        assert json.loads(request.content) == {"model": "llama3.2:1b", "stream": True}
        return httpx2.Response(
            200,
            content=ndjson(
                {"status": "pulling manifest"},
                {"status": "pulling abc", "digest": "abc", "total": 200, "completed": 50},
                {"status": "success"},
            ),
        )

    steps = [step async for step in provider(handler).pull_model("llama3.2:1b")]

    assert [(s.status, s.total, s.completed) for s in steps] == [
        ("pulling manifest", None, None),
        ("pulling abc", 200, 50),
        ("success", None, None),
    ]


async def test_pull_error_line_in_the_stream_fails() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(
            200,
            content=ndjson(
                {"status": "pulling manifest"},
                {"error": "pull model manifest: file does not exist"},
            ),
        )

    with pytest.raises(ModelNotFoundError, match="does not exist"):
        [step async for step in provider(handler).pull_model("nope:1b")]


async def test_chat_streams_text_and_reports_the_measurements() -> None:
    bodies: list[dict[str, Any]] = []

    def handler(request: httpx2.Request) -> httpx2.Response:
        bodies.append(json.loads(request.content))
        return httpx2.Response(
            200,
            content=ndjson(
                {"message": {"role": "assistant", "content": "Hel"}, "done": False},
                {"message": {"role": "assistant", "content": "lo"}, "done": False},
                {
                    "message": {"role": "assistant", "content": ""},
                    "done": True,
                    "total_duration": 2_000_000_000,
                    "load_duration": 500_000_000,
                    "prompt_eval_count": 12,
                    "eval_count": 20,
                    "eval_duration": 1_000_000_000,
                },
            ),
        )

    chunks = [
        chunk
        async for chunk in provider(handler).chat(
            "m",
            [Message("user", "hi")],
            ChatOptions(temperature=0.1, num_ctx=4096),
            {"type": "object"},
        )
    ]

    assert "".join(c.text for c in chunks) == "Hello"
    completion = chunks[-1].completion
    assert completion is not None
    assert completion.total_duration_ms == 2000
    assert completion.load_duration_ms == 500
    assert (completion.prompt_tokens, completion.completion_tokens) == (12, 20)
    assert completion.generation_duration_ms == 1000
    assert bodies == [
        {
            "model": "m",
            "messages": [{"role": "user", "content": "hi"}],
            "stream": True,
            "options": {"temperature": 0.1, "num_ctx": 4096},
            "format": {"type": "object"},
        }
    ]


async def test_chat_cut_before_done_is_an_error() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(
            200, content=ndjson({"message": {"role": "assistant", "content": "x"}, "done": False})
        )

    with pytest.raises(ProviderError, match="without finishing"):
        [
            chunk
            async for chunk in provider(handler).chat("m", [Message("user", "hi")], ChatOptions())
        ]


async def test_chat_with_a_missing_model_is_model_not_found() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(404, json={"error": 'model "m" not found, try pulling it first'})

    with pytest.raises(ModelNotFoundError):
        [
            chunk
            async for chunk in provider(handler).chat("m", [Message("user", "hi")], ChatOptions())
        ]


async def test_long_provider_messages_are_cut() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(500, json={"error": "x" * 5000})

    with pytest.raises(ProviderError) as error:
        await provider(handler).list_models()
    assert len(error.value.message) <= 300


async def test_non_json_answer_is_a_provider_error() -> None:
    def handler(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(200, content=b"<html>")

    with pytest.raises(ProviderError, match="unexpected answer"):
        await provider(handler).list_models()
