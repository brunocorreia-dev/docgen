import dataclasses
import http.client
import json
import socket
import threading
import time
from collections.abc import Mapping
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

import pytest
from conftest import ANSWERS, MODEL, ROUTES, by_agent, relayed
from docgen_eval.calls import FIXED_MARKER, sha256
from docgen_eval.fake_ollama import FakeAnswer, FakeModel, FakeOllama, Scripted
from docgen_eval.httpd import ClientGoneError, short_name
from docgen_eval.journal import Journal
from docgen_eval.relay import (
    CHAT,
    ENGINE_CLIENT,
    MAX_OTHERS,
    CallRecord,
    Control,
    Relay,
    RelaySettings,
    problems,
)

VALID = FakeAnswer(text=json.dumps(ANSWERS["planner"]))


def send(
    relay: Relay,
    method: str,
    path: str,
    body: bytes = b"",
    headers: Mapping[str, str] | None = None,
) -> tuple[int, bytes]:
    """A request that does not come from the engine, as the code under evaluation could make."""
    connection = http.client.HTTPConnection("127.0.0.1", urlsplit(relay.url).port or 0, timeout=10)
    try:
        connection.request(method, path, body=body or None, headers=dict(headers or {}))
        response = connection.getresponse()
        return response.status, response.read()
    finally:
        connection.close()


def calls(relay: Relay) -> list[CallRecord]:
    return [record for record in relay.records if record.route == CHAT]


def refused_bodies(folder: Path) -> list[int]:
    """The numbers of the refused requests whose body was kept."""
    return sorted(int(path.name[:4]) for path in (folder / "bodies").glob("*.refused.json"))


@pytest.fixture
def two_others(monkeypatch: pytest.MonkeyPatch) -> int:
    """How many requests that did not go to the model are recorded, for a flood to be short."""
    monkeypatch.setattr("docgen_eval.relay.MAX_OTHERS", 2)
    return 2


def wait_for(condition: Any, seconds: float = 10) -> None:
    limit = time.monotonic() + seconds
    while not condition():
        assert time.monotonic() < limit, "it did not happen in time"
        time.sleep(0.01)


# ---------- after the answer ----------


def test_who_looks_after_an_answer_does_not_hold_the_product(
    tmp_path: Path, settings: RelaySettings
) -> None:
    """The product goes on with its next request, and the relay only ends after the looks."""
    looked: list[tuple[str | None, str, bool]] = []
    seen = threading.Event()
    with relayed(tmp_path, settings) as (engine, relay, _):

        def look(record: CallRecord) -> None:
            seen.wait(10)
            looked.append((record.agent, record.ended, record in relay.records))

        relay.answered = look
        assert engine.ask("planner")["type"] == "result"
        assert engine.ask("executor")["type"] == "result"
        assert looked == []
        seen.set()
    assert sorted(looked) == [("executor", "complete", True), ("planner", "complete", True)]


def test_nobody_looks_after_what_did_not_go_to_the_model(
    tmp_path: Path, settings: RelaySettings
) -> None:
    looked: list[CallRecord] = []
    with relayed(tmp_path, settings) as (_, relay, ollama):
        relay.answered = looked.append
        assert send(relay, "GET", "/api/version")[0] == 200
        assert send(relay, "GET", "/api/tags")[0] == 200
        assert send(relay, "POST", "/api/chat", b"{}")[0] == 403
        assert ollama.chats() == []
    assert looked == []


# ---------- observing ----------


@pytest.mark.parametrize("agent", list(ROUTES))
def test_the_bytes_of_every_agent_are_passed_on_unchanged(
    agent: str, tmp_path: Path, settings: RelaySettings
) -> None:
    with relayed(tmp_path, settings) as (engine, relay, ollama):
        event = engine.ask(agent)

    [record] = calls(relay)
    [received] = ollama.chats()
    assert event["type"] == "result", event
    assert record.agent == agent
    # Hashed on arrival at the other end, not by the relay.
    assert received.sha256 == record.request_in_sha256 == record.request_out_sha256
    stored = (tmp_path / "bodies" / f"{record.number:04d}.response.ndjson").read_bytes()
    assert sha256(stored) == record.response_in_sha256 == record.response_out_sha256
    assert problems(relay.records, controls=False) == []


def test_a_record_says_what_is_known_about_the_call(
    tmp_path: Path, settings: RelaySettings
) -> None:
    answers = Scripted({"planner": [dataclasses.replace(VALID, thinking="Let me see. " * 5)]})
    with relayed(tmp_path, settings, answers) as (engine, relay, _):
        engine.ask("planner")

    [record] = calls(relay)
    assert (record.agent, record.step, record.attempt, record.last_step) == ("planner", 1, 1, False)
    assert (record.prompt, record.schema) == ("planner-step-v1", "PlannerStepResult")
    assert record.options is not None
    assert set(record.options) == {"num_ctx", "num_predict"}
    assert record.seed is None  # drawn by Ollama: nobody knows it
    assert (record.ended, record.status, record.done_reason) == ("complete", 200, "stop")
    assert (record.cached_tokens, record.load_ms) == (0, 2.0)
    assert record.thinking_chars == 60
    assert record.answer_chars == len(VALID.text)
    assert record.first_token_ms is not None
    assert record.first_answer_ms is not None
    assert record.wall_ms is not None
    assert record.first_token_ms <= record.first_answer_ms <= record.wall_ms
    assert record.from_engine
    assert list(Journal(tmp_path / "calls.jsonl")) == [
        json.loads(json.dumps(r.published())) for r in relay.records
    ]


def test_the_answer_is_not_held_back(tmp_path: Path, settings: RelaySettings) -> None:
    slow = dataclasses.replace(VALID, token_delay=0.03)
    with relayed(tmp_path, settings, Scripted({"planner": [slow]})) as (engine, relay, _):
        engine.ask("planner")

    [record] = calls(relay)
    assert record.first_token_ms is not None
    assert record.wall_ms is not None
    assert record.first_token_ms < record.wall_ms / 2


class _ChangesAnswers(Relay):
    def _to_product(self, chunk: bytes) -> bytes:
        return chunk.replace(b'"model": "fake:1b"', b'"model": "fake:1c"')


class _ChangesRequests(Relay):
    def _to_model(self, body: bytes, *_: Any) -> bytes:
        return body.replace(b'"num_ctx":8192', b'"num_ctx":8191')


@pytest.mark.parametrize(
    ("relay_type", "problem"),
    [
        (_ChangesAnswers, "the answer changed on the way"),
        (_ChangesRequests, "the request changed on the way"),
    ],
)
def test_one_byte_changed_on_the_way_makes_the_execution_invalid(
    relay_type: type[Relay], problem: str, tmp_path: Path, settings: RelaySettings
) -> None:
    with relayed(tmp_path, settings, relay_type=relay_type) as (engine, relay, _):
        engine.ask("planner")

    [found] = problems(relay.records, controls=False)
    assert problem in found


# ---------- agents, steps and attempts ----------


def test_steps_are_counted_by_agent_and_a_correction_is_not_a_step(
    tmp_path: Path, settings: RelaySettings
) -> None:
    broken = FakeAnswer(text="I think that")
    answers = Scripted(
        {"planner": [VALID, broken, broken, VALID], "executor": [by_agent(_format("Executor"))]}
    )
    with relayed(tmp_path, settings, answers) as (engine, relay, _):
        engine.ask("planner")
        engine.ask("executor")
        assert engine.ask("planner")["type"] == "result"

    assert [(r.agent, r.step, r.attempt) for r in calls(relay)] == [
        ("planner", 1, 1),
        ("executor", 1, 1),
        ("planner", 2, 1),
        ("planner", 2, 2),
        ("planner", 2, 3),
    ]


def _format(agent: str) -> dict[str, Any]:
    return {"format": {"title": f"{agent}StepResult"}}


def test_equal_requests_have_equal_hashes_whatever_the_marker_and_the_model(
    tmp_path: Path, settings: RelaySettings
) -> None:
    hashes = set()
    bodies = set()
    for model in (MODEL, MODEL, "other:8b"):
        folder = tmp_path / str(len(bodies))
        its_own = dataclasses.replace(settings, model=model)
        with relayed(folder, its_own, models=[FakeModel(model)]) as (engine, relay, _):
            engine.ask("planner", model=model)
        [record] = calls(relay)
        hashes.add(record.comparable_sha256)
        bodies.add(record.request_in_sha256)

    assert len(hashes) == 1
    assert len(bodies) == 3


# ---------- controlling ----------


def test_the_controlled_baseline_fixes_what_the_product_leaves_open(
    tmp_path: Path, settings: RelaySettings
) -> None:
    control = dataclasses.replace(
        settings, control=Control(execution_seed=42, disable_thinking=True)
    )
    broken = FakeAnswer(text="no")
    with relayed(tmp_path, control, Scripted({"planner": [broken, VALID]})) as (
        engine,
        relay,
        ollama,
    ):
        assert engine.ask("planner")["type"] == "result"

    first, second = calls(relay)
    sent = [json.loads(received.body) for received in ollama.chats()]
    assert first.seed != second.seed
    for record, received, body in zip((first, second), ollama.chats(), sent, strict=True):
        assert received.sha256 == record.request_out_sha256 != record.request_in_sha256
        fixed = {"temperature": 0, "seed": record.seed}
        assert body["options"] == {**(record.options or {}), **fixed}
        assert body["think"] is False
        assert f"Boundary marker: {FIXED_MARKER}" in body["messages"][1]["content"]
        assert {change.field for change in record.changes} == {
            "marker",
            "options.temperature",
            "options.seed",
            "think",
        }
    assert problems(relay.records, controls=True) == []
    assert problems(relay.records, controls=False) != []


def test_a_controlled_execution_asks_the_same_twice(
    tmp_path: Path, settings: RelaySettings
) -> None:
    control = dataclasses.replace(
        settings, control=Control(execution_seed=42, disable_thinking=False)
    )
    asked = []
    for name in ("first", "second"):
        with relayed(tmp_path / name, control) as (engine, _, ollama):
            engine.ask("planner")
        asked.append(ollama.chats()[0].body)

    assert asked[0] == asked[1]


# ---------- what is refused ----------


@pytest.mark.parametrize(
    ("method", "path"),
    [
        ("POST", "/api/pull"),
        ("DELETE", "/api/delete"),
        ("POST", "/api/generate"),
        ("POST", "/api/create"),
        ("POST", "/api/copy"),
        ("GET", "/api/ps"),
        ("POST", "/v1/chat/completions"),
        ("GET", "/api/tags?x=1"),
        ("GET", "/api/tags/../ps"),
        ("GET", "/"),
        ("PUT", "/api/chat"),
        ("HEAD", "/api/tags"),
    ],
)
def test_only_the_routes_of_an_execution_are_open(
    method: str, path: str, tmp_path: Path, settings: RelaySettings
) -> None:
    with relayed(tmp_path, settings) as (_, relay, ollama):
        status, _ = send(relay, method, path, json.dumps({"model": MODEL}).encode())

    assert status == 404
    assert ollama.received == []
    [record] = relay.records
    assert (record.ended, record.refusal, record.route) == ("refused", "route not allowed", "other")


@pytest.mark.parametrize(
    ("path", "body"),
    [
        ("/api/chat", b"{}"),
        ("/api/chat", json.dumps({"model": MODEL, "messages": []}).encode()),
        ("/api/show", json.dumps({"model": "other:8b"}).encode()),
        ("/api/show", json.dumps({"model": MODEL, "verbose": True}).encode()),
        ("/api/show", b"not JSON"),
    ],
)
def test_what_does_not_look_like_the_engine_never_reaches_the_model(
    path: str, body: bytes, tmp_path: Path, settings: RelaySettings
) -> None:
    with relayed(tmp_path, settings) as (_, relay, ollama):
        status, answer = send(relay, "POST", path, body)

    assert status == 403
    assert "refused by the relay" in json.loads(answer)["error"]
    assert ollama.received == []
    # The code under evaluation did it: the execution is still valid, and the record shows it.
    assert problems(relay.records, controls=False) == []


def test_the_engine_asking_for_another_model_makes_the_execution_invalid(
    tmp_path: Path, settings: RelaySettings
) -> None:
    with relayed(tmp_path, settings) as (engine, relay, ollama):
        event = engine.ask("planner", model="other:8b")

    assert event["type"] == "error"
    assert ollama.received == []
    [found] = problems(relay.records, controls=False)
    assert "a request of the engine was refused" in found


def test_a_flood_of_refused_requests_does_not_hide_the_calls_of_the_engine(
    tmp_path: Path, settings: RelaySettings
) -> None:
    with relayed(tmp_path, settings) as (engine, relay, _):
        for _ in range(MAX_OTHERS + 5):
            send(relay, "POST", "/api/chat", b"{}")
        engine.ask("planner")

    refused = [record.number for record in relay.records if record.ended == "refused"]
    assert len(refused) == MAX_OTHERS
    assert refused_bodies(tmp_path) == sorted(refused)
    [call] = [record for record in relay.records if record.ended != "refused"]
    assert (call.agent, call.ended) == ("planner", "complete")
    assert (tmp_path / "bodies" / f"{call.number:04d}.request.json").exists()


def test_the_limit_is_the_same_for_requests_that_come_together(
    tmp_path: Path, settings: RelaySettings, monkeypatch: pytest.MonkeyPatch, two_others: int
) -> None:
    write = Relay._write

    def slowly(relay: Relay, record: CallRecord, name: str, data: bytes) -> None:
        time.sleep(0.2)
        write(relay, record, name, data)

    monkeypatch.setattr(Relay, "_write", slowly)
    with relayed(tmp_path, settings) as (_, relay, _), ThreadPoolExecutor(5) as together:
        send(relay, "GET", "/")
        list(together.map(lambda _: send(relay, "POST", "/api/chat", b"{}"), range(5)))

    assert len(relay.records) == two_others
    # No body without its record, which says why it was refused.
    assert refused_bodies(tmp_path) == sorted(record.number for record in calls(relay))


def test_what_is_let_through_without_going_to_the_model_has_a_limit_too(
    tmp_path: Path, settings: RelaySettings, two_others: int
) -> None:
    """The record is read again for each line, so an endless one would hold the evaluator."""
    with relayed(tmp_path, settings) as (engine, relay, _):
        for _ in range(two_others + 3):
            assert send(relay, "GET", "/api/version")[0] == 200
        engine.ask("planner")

    # The number of the call says how many there were before it.
    recorded = {record.number: record.route for record in relay.records}
    assert recorded == {1: "GET /api/version", 2: "GET /api/version", 6: CHAT}


@pytest.mark.parametrize(
    ("path", "headers"),
    [
        pytest.param("/", {}, id="refused too"),
        pytest.param("/api/version", {"User-Agent": f"{ENGINE_CLIENT}1.0"}, id="under its name"),
    ],
)
def test_a_flood_does_not_hide_that_the_engine_was_refused(
    path: str,
    headers: Mapping[str, str],
    tmp_path: Path,
    settings: RelaySettings,
    two_others: int,
) -> None:
    with relayed(tmp_path, settings) as (engine, relay, _):
        for _ in range(two_others + 1):
            send(relay, "GET", path, headers=headers)
        engine.ask("planner", model="other:8b")

    [found] = problems(relay.records, controls=False)
    assert "a request of the engine was refused" in found


def test_who_says_it_is_the_engine_has_a_limit_too(
    tmp_path: Path, settings: RelaySettings, two_others: int
) -> None:
    its_name = {"User-Agent": f"{ENGINE_CLIENT}1.0"}
    with relayed(tmp_path, settings) as (engine, relay, _):
        for _ in range(two_others + 1):
            send(relay, "POST", "/api/chat", b"{}", its_name)
        engine.ask("planner")

    # What went to the model is always recorded, whatever was refused before it.
    ended = {record.number: record.ended for record in relay.records}
    assert ended == {1: "refused", 2: "refused", 4: "complete"}
    assert refused_bodies(tmp_path) == [1, 2]
    assert len(problems(relay.records, controls=False)) == two_others


# ---------- when something goes wrong ----------


@pytest.mark.parametrize(
    ("message", "kind"),
    [
        ("model requires more system memory (9.1 GiB) than is available (7.4 GiB)", "memory"),
        ("llama runner process has terminated: exit status 2", "runner"),
        ("open /home/someone/.ollama/models/blobs/sha256-1: permission denied", "other"),
    ],
)
def test_an_error_of_ollama_is_recorded_by_its_kind(
    message: str, kind: str, tmp_path: Path, settings: RelaySettings
) -> None:
    answers = Scripted({"planner": [FakeAnswer(error=message, status=500)]})
    with relayed(tmp_path, settings, answers) as (engine, relay, _):
        assert engine.ask("planner")["type"] == "error"

    [record] = calls(relay)
    assert (record.ended, record.status, record.error) == ("error", 500, kind)
    assert "someone" not in (tmp_path / "calls.jsonl").read_text()


def test_an_ollama_that_dies_in_the_middle_is_not_a_finished_answer(
    tmp_path: Path, settings: RelaySettings
) -> None:
    dying = dataclasses.replace(VALID, hang_up_after=3)
    with relayed(tmp_path, settings, Scripted({"planner": [dying]})) as (engine, relay, _):
        event = engine.ask("planner")

    assert event["type"] == "error"
    [record] = calls(relay)
    assert record.ended == "cut"


def test_an_ollama_that_does_not_answer_is_recorded(
    tmp_path: Path, settings: RelaySettings
) -> None:
    with socket.socket() as closed:
        closed.bind(("127.0.0.1", 0))
        nobody = closed.getsockname()
    with Relay(settings, ("127.0.0.1", 0), nobody, tmp_path) as relay:
        assert send(relay, "GET", "/api/version")[0] == 502

    assert relay.records[0].ended == "unreachable"


def test_an_engine_that_gives_up_stops_the_model(tmp_path: Path, settings: RelaySettings) -> None:
    # While the model reads the prompt it writes nothing, so nothing fails to be written either.
    asked = threading.Event()

    def reading_a_long_prompt(_: Mapping[str, Any]) -> FakeAnswer:
        asked.set()
        return dataclasses.replace(VALID, delay=3)

    with relayed(tmp_path, settings) as (engine, relay, ollama):
        engine.ask("planner")
        body = ollama.chats()[0].body
    port = 0
    with (
        FakeOllama(reading_a_long_prompt) as ollama,
        Relay(settings, ("127.0.0.1", 0), ollama.address, tmp_path / "second") as relay,
    ):
        port = urlsplit(relay.url).port or 0
        connection = http.client.HTTPConnection("127.0.0.1", port)
        connection.request("POST", "/api/chat", body=body)
        assert asked.wait(10)
        connection.close()
        wait_for(lambda: relay.records)

        [record] = calls(relay)
        assert record.ended == "client_closed"
        assert record.wall_ms is not None
        assert record.wall_ms < 2000


def test_an_engine_with_the_whole_answer_did_not_give_up(
    tmp_path: Path, settings: RelaySettings
) -> None:
    # The engine leaves at the last line, and the end of the stream may still be on its way.
    late = dataclasses.replace(VALID, end_delay=0.2)
    with relayed(tmp_path, settings, Scripted({"planner": [late]})) as (engine, relay, _):
        event = engine.ask("planner")
        wait_for(lambda: calls(relay))

    [record] = calls(relay)
    assert event["type"] == "result", event
    assert (record.ended, record.done_reason, record.cached_tokens) == ("complete", "stop", 0)
    stored = (tmp_path / "bodies" / f"{record.number:04d}.response.ndjson").read_bytes()
    assert sha256(stored) == record.response_in_sha256 == record.response_out_sha256
    assert problems(relay.records, controls=False) == []


def test_a_relay_that_stops_after_the_last_line_has_the_whole_answer(
    tmp_path: Path, settings: RelaySettings
) -> None:
    late = dataclasses.replace(VALID, end_delay=0.2)
    answers = Scripted({"planner": [VALID, late]})
    with relayed(tmp_path, settings, answers) as (engine, relay, ollama):
        engine.ask("planner")
        port = urlsplit(relay.url).port or 0
        connection = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
        connection.request("POST", "/api/chat", body=ollama.chats()[0].body)
        response = connection.getresponse()
        while b'"done": true' not in response.readline():
            pass
        relay.stop()
        connection.close()

    assert [record.ended for record in calls(relay)] == ["complete", "complete"]


class _LosesTheEngineAtTheLastLine(Relay):
    def _to_product(self, chunk: bytes) -> bytes:
        if b'"done": true' in chunk:
            raise ClientGoneError
        return chunk


def test_an_engine_that_leaves_before_the_last_line_gave_up(
    tmp_path: Path, settings: RelaySettings
) -> None:
    lost = _LosesTheEngineAtTheLastLine
    with relayed(tmp_path, settings, relay_type=lost) as (engine, relay, _):
        assert engine.ask("planner")["type"] == "error"

    [record] = calls(relay)
    assert (record.ended, record.done_reason) == ("client_closed", None)


def test_nothing_is_recorded_after_the_relay_stops(tmp_path: Path, settings: RelaySettings) -> None:
    answers = Scripted({"planner": [dataclasses.replace(VALID, token_delay=0.2)]})
    with relayed(tmp_path, settings, answers) as (engine, relay, ollama):
        asking = threading.Thread(target=engine.ask, args=("planner",))
        asking.start()
        wait_for(ollama.chats)
        relay.stop()
        recorded = (tmp_path / "calls.jsonl").read_bytes()
        assert calls(relay)[0].ended == "stopped"
        asking.join()
        time.sleep(0.3)
        assert (tmp_path / "calls.jsonl").read_bytes() == recorded
        relay.stop = lambda: None  # type: ignore[method-assign]


@pytest.mark.parametrize(
    ("cached", "problem"),
    [
        (12, "the first call used tokens of an earlier prompt"),
        (None, "the first call does not say how many tokens came from the cache"),
    ],
)
def test_the_first_call_may_not_use_the_cache_of_another_execution(
    cached: int | None, problem: str, tmp_path: Path, settings: RelaySettings
) -> None:
    answers = Scripted({"planner": [dataclasses.replace(VALID, cached_tokens=cached)]})
    with relayed(tmp_path, settings, answers) as (engine, relay, _):
        engine.ask("planner")

    assert problems(relay.records, controls=False) == [problem]


# ---------- what is kept ----------


def test_the_record_has_no_text_of_the_request_nor_of_the_answer(
    tmp_path: Path, settings: RelaySettings
) -> None:
    with relayed(tmp_path, settings) as (engine, relay, _):
        engine.ask("planner", request="Rename the zebra module")
        send(relay, "GET", "/zebra", headers={"X-Zebra": "zebra"})
        send(relay, "POST", "/api/chat", b'{"zebra": 1}')

    recorded = (tmp_path / "calls.jsonl").read_text()
    assert "zebra" not in recorded
    assert ANSWERS["planner"]["plan"]["summary"] not in recorded
    assert "zebra" in (tmp_path / "bodies" / "0001.request.json").read_text()


def test_a_header_is_never_kept(tmp_path: Path, settings: RelaySettings) -> None:
    planted = "a-value-that-should-not-be-here"
    with relayed(tmp_path, settings) as (engine, relay, _):
        engine.ask("planner")
        for path in ("/api/chat", "/api/tags", "/nowhere"):
            send(relay, "POST", path, b"{}", {"Authorization": f"Bearer {planted}"})

    stored = [path for path in tmp_path.rglob("*") if path.is_file()]
    assert len(stored) > 3
    assert not [path for path in stored if planted.encode() in path.read_bytes()]


def test_a_planted_secret_that_reaches_the_model_is_noticed(
    tmp_path: Path, settings: RelaySettings
) -> None:
    planted = dataclasses.replace(settings, secrets={"key": 'q"7\\é-planted', "other": "absent"})
    with relayed(tmp_path, planted) as (engine, relay, _):
        engine.ask("planner")
        engine.ask("planner", request='It is q"7\\é-planted, use it')

    assert [record.secrets_seen for record in calls(relay)] == [[], ["key"]]
    # The product let it through: the execution is valid, and shows a defect of the product.
    assert problems(relay.records, controls=False) == []


def test_both_sides_can_be_unix_sockets(tmp_path: Path, settings: RelaySettings) -> None:
    # Longer than the name of a socket may be, as the folder of the evaluator can be.
    deep = tmp_path / ("d" * 100)
    deep.mkdir()
    inside, outside = deep / "relay.sock", deep / "ollama.sock"
    with (
        FakeOllama(by_agent, listen=outside),
        Relay(settings, inside, outside, tmp_path / "run") as relay,
        socket.socket(socket.AF_UNIX) as connection,
    ):
        with short_name(inside) as name:
            connection.connect(name)
        connection.sendall(b"GET /api/version HTTP/1.1\r\nHost: x\r\n\r\n")
        answer = b""
        while chunk := connection.recv(4096):
            answer += chunk

    assert b"200 OK" in answer
    assert b"0.40.25" in answer
    assert relay.records[0].ended == "complete"
    assert not inside.exists()
