"""What the evaluator asks of Ollama, against the fake one (plan, sections 6.1, 7.3 and 7.4)."""

import itertools
import socket
from typing import Any

import pytest
from conftest import MODEL, OTHER_MODEL
from docgen_eval.fake_ollama import PLAIN, VERSION, FakeAnswer, FakeModel, FakeOllama
from docgen_eval.provider import (
    NOT_LOADED,
    OUT_OF_MEMORY,
    Loaded,
    NotLoadedError,
    Provider,
    ProviderError,
    RemoteModelError,
)


def fake(*models: FakeModel, answers: Any = lambda _: PLAIN) -> FakeOllama:
    return FakeOllama(answers, models or (FakeModel(MODEL), FakeModel(OTHER_MODEL)))


def test_the_model_is_loaded_again_and_alone() -> None:
    with fake() as ollama:
        provider = Provider(ollama.address)
        assert provider.version() == VERSION
        assert provider.renew(OTHER_MODEL, 4096).window == 4096
        for loads in (2, 3):
            assert provider.renew(MODEL, 8192) == Loaded(8192, bytes=1, video_bytes=0, load_ms=2.0)
            assert (ollama.loaded, ollama.loads) == (MODEL, loads)
        assert (provider.window(MODEL), provider.window(OTHER_MODEL)) == (8192, None)
        provider.unload()
        assert ollama.loaded is None


def test_a_model_that_does_not_go_away_is_no_clean_start(monkeypatch: pytest.MonkeyPatch) -> None:
    with fake() as ollama:
        provider = Provider(ollama.address)
        provider.renew(OTHER_MODEL, 4096)
        said_so = lambda client, *_: client.answer_json(200, {})  # noqa: E731
        monkeypatch.setattr(ollama, "_load_or_unload", said_so)
        with pytest.raises(ProviderError, match="not unloaded"):
            provider.renew(MODEL, 8192)


@pytest.mark.parametrize(
    ("status", "error", "expected"),
    [
        (500, "model requires more system memory (24.0 GiB) than is available", OUT_OF_MEMORY),
        (500, "unable to load model: unknown model architecture: 'next'", NOT_LOADED),
        (503, "server busy, please try again", None),
        (404, "model 'fake:1b' not found", None),
    ],
)
def test_a_model_that_does_not_load_is_not_an_ollama_that_is_busy(
    monkeypatch: pytest.MonkeyPatch, status: int, error: str, expected: str | None
) -> None:
    with fake() as ollama:
        monkeypatch.setattr(
            ollama,
            "_load_or_unload",
            lambda client, model, request: client.answer_json(status, {"error": error}),
        )
        with pytest.raises(NotLoadedError if expected else ProviderError) as refused:
            Provider(ollama.address).renew(MODEL, 8192)
    # The words of Ollama have names and sizes of the machine, and these ones are published.
    assert str(refused.value) == (expected or f"the load of the model answered {status}")


def test_the_facts_of_a_model() -> None:
    thinking = {"values": [True, False], "default": True}
    model = FakeModel(MODEL, digest="a" * 64, thinking=thinking, renderer="qwen9")
    with fake(model, FakeModel(OTHER_MODEL)) as ollama:
        provider = Provider(ollama.address)
        facts = provider.describe(MODEL)
        assert provider.describe(OTHER_MODEL)["templateFrom"] == "model"
    assert (facts["digest"], facts["quantization"]) == ("a" * 64, "Q4_K_M")
    assert facts["templateFrom"] == "ollama: qwen9"
    assert facts["license"] == "Apache License 2.0"
    assert facts["parameters"] == ["temperature 0.7"]
    assert facts["reasoning"] == thinking


def test_a_model_of_somebody_elses_computer_is_refused() -> None:
    with fake(FakeModel(MODEL, remote_host="https://example.org")) as ollama:
        provider = Provider(ollama.address)
        with pytest.raises(RemoteModelError):
            provider.describe(MODEL)
        with pytest.raises(ProviderError, match="not there"):
            provider.describe(OTHER_MODEL)


def test_whether_the_reasoning_can_be_disabled() -> None:
    with fake(FakeModel(MODEL), FakeModel(OTHER_MODEL, always_thinks=True)) as ollama:
        provider = Provider(ollama.address)
        assert provider.reasoning_can_be_disabled(MODEL, 8192)
        assert not provider.reasoning_can_be_disabled(OTHER_MODEL, 8192)


def test_whether_the_same_seed_gives_the_same_answer() -> None:
    count = itertools.count()
    with (
        fake() as same,
        fake(answers=lambda _: FakeAnswer(text=f"Answer {next(count)}.")) as another,
    ):
        assert Provider(same.address).repeats(MODEL, 8192, disable_thinking=True)
        assert same.loads == 2
        assert not Provider(another.address).repeats(MODEL, 8192, disable_thinking=False)


def test_an_ollama_that_is_not_there_is_a_failure_of_the_infrastructure() -> None:
    with socket.create_server(("127.0.0.1", 0)) as server:
        address = server.getsockname()
    provider = Provider(address)
    with pytest.raises(ProviderError):
        provider.version()
    assert provider.window(MODEL) is None
    assert issubclass(ProviderError, OSError)
