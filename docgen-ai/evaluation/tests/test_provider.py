"""What the evaluator asks of Ollama, against the fake one (plan, sections 6.1, 7.3 and 7.4)."""

import http.client
import itertools
import socket
import threading
from typing import Any

import pytest
from conftest import MODEL, OTHER_MODEL
from docgen_eval import provider as providers
from docgen_eval.fake_ollama import PLAIN, VERSION, FakeAnswer, FakeModel, FakeOllama
from docgen_eval.provider import (
    NOT_LOADED,
    OUT_OF_MEMORY,
    IncompleteError,
    Loaded,
    Named,
    NotLoadedError,
    Provider,
    ProviderError,
    RemoteModelError,
)
from test_identity import PS, TAGS, Ollama, says


def fake(*models: FakeModel, answers: Any = lambda _: PLAIN) -> FakeOllama:
    return FakeOllama(answers, models or (FakeModel(MODEL), FakeModel(OTHER_MODEL)))


def test_the_model_is_loaded_again_and_alone() -> None:
    with fake(FakeModel(MODEL, load_seconds=0.05), FakeModel(OTHER_MODEL)) as ollama:
        provider = Provider(ollama.address)
        assert provider.version() == VERSION
        assert provider.renew(OTHER_MODEL, 4096).window == 4096
        for loads in (2, 3):
            loaded = provider.renew(MODEL, 8192)
            assert loaded == Loaded(8192, bytes=1, video_bytes=0, load_ms=loaded.load_ms)
            assert loaded.load_ms >= 50
            # One that is about to leave would still answer, with the last requests in its cache.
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
        monkeypatch.setattr(providers, "UNLOAD_SECONDS", 0.2)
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


def test_which_model_has_a_name_now() -> None:
    with fake(FakeModel(MODEL, digest="a" * 64)) as ollama:
        provider = Provider(ollama.address)
        assert provider.named(MODEL) == Named("a" * 64, ollama.models[MODEL].modified)
        ollama.models[MODEL] = FakeModel(MODEL, digest="b" * 64, modified="later")
        assert provider.named(MODEL) == Named("b" * 64, "later")
        assert provider.named(OTHER_MODEL) is None
    with pytest.raises(ProviderError):
        provider.named(MODEL)


LISTED = {"name": MODEL, "digest": "a" * 64, "modified_at": "2026-12-26T00:00:00Z"}
both_lists = pytest.mark.parametrize("route", [TAGS, PS])


def in_the_list(route: str, answer: Any) -> Any:
    """What the provider makes of a list that has this."""
    with Ollama() as ollama:
        says(route, answer)(ollama)
        provider = Provider(ollama.address)
        return provider.named(MODEL) if route == TAGS else provider.loaded(MODEL)


@pytest.mark.parametrize(
    "answer",
    [{}, [], {"models": None}, {"models": {}}, {"models": [None]}, {"models": [{"name": ""}]}],
    ids=str,
)
@both_lists
def test_what_is_not_a_list_does_not_say_that_a_model_is_not_there(route: str, answer: Any) -> None:
    with pytest.raises(IncompleteError, match="not a list of models"):
        in_the_list(route, answer)


@pytest.mark.parametrize("digest", [None, "", 7, "a" * 12, "a" * 65, "A" * 64, f"md5:{'a' * 64}"])
@both_lists
def test_only_a_whole_digest_says_which_model_it_is(route: str, digest: Any) -> None:
    """The beginning of one is of many models, and what is not there is of none."""
    for entry in ({**LISTED, "digest": digest}, {"name": MODEL, "modified_at": "2026"}):
        with pytest.raises(IncompleteError, match="nobody said which model it is"):
            in_the_list(route, {"models": [entry]})


@pytest.mark.parametrize("modified", [None, "", 7])
def test_when_a_name_was_written_is_not_made_up(modified: Any) -> None:
    with pytest.raises(IncompleteError, match="nobody said when its name was written"):
        in_the_list(TAGS, {"models": [{**LISTED, "modified_at": modified}]})


@both_lists
def test_a_list_that_does_not_come_does_not_hold_an_execution(
    monkeypatch: pytest.MonkeyPatch, route: str
) -> None:
    """A model may take minutes to load, and a list may not: it is read after each answer."""
    monkeypatch.setattr(providers, "LOOK_SECONDS", 0.1)
    over = threading.Event()
    with Ollama() as ollama:
        ollama.says[route] = lambda _: over.wait(5)
        provider = Provider(ollama.address)
        with pytest.raises(ProviderError, match="TimeoutError"):
            _ = provider.named(MODEL) if route == TAGS else provider.loaded(MODEL)
        over.set()


@both_lists
def test_what_is_missing_of_another_model_does_not_matter(route: str) -> None:
    entries = [{"name": OTHER_MODEL}, {**LISTED, "digest": f"sha256:{'a' * 64}"}]
    known = in_the_list(route, {"models": entries})
    assert known == (Named("a" * 64, LISTED["modified_at"]) if route == TAGS else ["a" * 64])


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
    # A failure is not an answer, or a model would reason in the controlled baseline for nothing.
    stopped = FakeAnswer(error="model runner has unexpectedly stopped", status=500)
    with fake(answers=lambda _: stopped) as ollama, pytest.raises(ProviderError, match="500"):
        Provider(ollama.address).reasoning_can_be_disabled(MODEL, 8192)


def test_whether_the_same_seed_gives_the_same_answer() -> None:
    count = itertools.count()
    with (
        fake() as same,
        fake(answers=lambda _: FakeAnswer(text=f"Answer {next(count)}.")) as another,
    ):
        assert Provider(same.address).repeats(MODEL, 8192, disable_thinking=True)
        assert same.loads == 2
        assert not Provider(another.address).repeats(MODEL, 8192, disable_thinking=False)


def test_the_simulated_one_only_answers_to_a_local_name_too() -> None:
    with fake() as ollama:
        connection = http.client.HTTPConnection(*ollama.address)
        connection.request("GET", "/api/version", headers={"Host": "ollama.sock"})
        assert connection.getresponse().status == 403
        connection.close()


def test_an_ollama_that_is_not_there_is_a_failure_of_the_infrastructure() -> None:
    with socket.create_server(("127.0.0.1", 0)) as server:
        address = server.getsockname()
    provider = Provider(address)
    with pytest.raises(ProviderError):
        provider.version()
    assert provider.window(MODEL) is None
    assert issubclass(ProviderError, OSError)
