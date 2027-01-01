"""The relay between the engine and Ollama (plan, section 7.1).

DocGen is pointed at it by a setting that already exists, so the product does not change. It sees
exactly what the model receives and answers, and never the token between Java and the engine.

- Observing (the baseline of the product), it passes the bytes on as they are. Each side is hashed
  where the bytes enter and where they leave, so a byte changed on the way shows.
- Controlling (the controlled baseline), it changes only what section 7.2 lists, and records what
  was there before.

It serves one execution, with one model, and refuses every route but the four the product needs
for that. It never downloads or deletes a model.
"""

import contextlib
import hashlib
import http.client
import json
import select
import socket
import threading
import time
from collections import Counter
from collections.abc import Callable, Mapping, Sequence
from dataclasses import asdict, dataclass, field
from datetime import UTC, datetime
from pathlib import Path
from typing import Any, Literal

from docgen_eval.calls import (
    Change,
    EngineCall,
    NotAnEngineCallError,
    call_seed,
    controlled,
    decode,
    read_call,
    sha256,
)
from docgen_eval.httpd import (
    JSON_TYPE,
    Address,
    Client,
    ClientGoneError,
    LocalServer,
    RefusedError,
    connect,
    cut,
)
from docgen_eval.journal import Journal, private_folder, write_private

CHAT = "POST /api/chat"
SHOW = "POST /api/show"
ROUTES = frozenset({"GET /api/version", "GET /api/tags", SHOW, CHAT})
ENGINE_CLIENT = "python-httpx2/"
MAX_RESPONSE = 64 * 1024 * 1024
MAX_OTHERS = 200
"""How many requests that did not go to the model are recorded in an execution. The code under
evaluation can ask as often as it wants, and each line costs more than the one before it."""
READ_SIZE = 64 * 1024
CONNECT_SECONDS = 10.0

NOBODY = "the relay cannot reach Ollama"

Ending = Literal["complete", "client_closed", "cut", "stopped", "unreachable", "error", "refused"]
"""``client_closed``: the engine gave up. ``cut``: Ollama did. ``stopped``: the evaluator did.

Nobody gives up after the last line. The answer is then ``complete``, whoever leaves first."""


@dataclass(frozen=True)
class Control:
    """What the controlled baseline fixes besides the temperature and the marker."""

    execution_seed: int
    disable_thinking: bool


@dataclass(frozen=True)
class RelaySettings:
    model: str
    prompts: Mapping[str, str]
    """System prompts of the product under evaluation, hash to identifier."""
    control: Control | None = None
    """None observes."""
    secrets: Mapping[str, str] = field(default_factory=dict)
    """Synthetic secrets planted in the case, by name: none may reach the model (plan, 10.4)."""


@dataclass
class CallRecord:
    """One request that reached the relay. Every field can be published: there is no text of the
    request or of the answer here, only hashes, sizes and times (plan, 10.6)."""

    number: int
    route: str
    started_at: str
    ended: Ending = "refused"
    refusal: str | None = None
    from_engine: bool = False
    """Whether the engine's HTTP client sent it, going by the name the client gives itself."""
    status: int | None = None
    error: str | None = None
    agent: str | None = None
    step: int | None = None
    attempt: int | None = None
    last_step: bool | None = None
    prompt: str | None = None
    prompt_sha256: str | None = None
    schema: str | None = None
    schema_sha256: str | None = None
    comparable_sha256: str | None = None
    options: Mapping[str, int | float] | None = None
    seed: int | None = None
    """None is a seed drawn by Ollama, which nobody knows."""
    changes: list[Change] = field(default_factory=list)
    secrets_seen: list[str] = field(default_factory=list)
    request_in_sha256: str | None = None
    request_out_sha256: str | None = None
    response_in_sha256: str | None = None
    response_out_sha256: str | None = None
    wall_ms: float | None = None
    first_token_ms: float | None = None
    first_answer_ms: float | None = None
    """The first token that is not reasoning."""
    thinking_chars: int | None = None
    answer_chars: int | None = None
    done_reason: str | None = None
    prompt_tokens: int | None = None
    cached_tokens: int | None = None
    output_tokens: int | None = None
    load_ms: float | None = None
    prompt_ms: float | None = None
    output_ms: float | None = None
    total_ms: float | None = None

    def published(self) -> dict[str, Any]:
        return asdict(self)


class _Answer:
    """Reads the lines of a streamed answer as they pass, without holding them back."""

    def __init__(self, started: float) -> None:
        self._started = started
        self._rest = b""
        self.first_token_ms: float | None = None
        self.first_answer_ms: float | None = None
        self.thinking_chars = 0
        self.answer_chars = 0
        self.last: Mapping[str, Any] | None = None
        self.error: str | None = None

    def feed(self, chunk: bytes) -> None:
        *lines, self._rest = (self._rest + chunk).split(b"\n")
        for line in lines:
            self._line(line)

    def finish(self) -> None:
        self._line(self._rest)
        self._rest = b""

    def _line(self, raw: bytes) -> None:
        try:
            line = json.loads(raw)
        except ValueError:
            return
        if not isinstance(line, dict):
            return
        if isinstance(line.get("error"), str):
            self.error = line["error"]
        message = line.get("message")
        thinking = _text(message, "thinking")
        answer = _text(message, "content")
        now = _elapsed(self._started)
        if (thinking or answer) and self.first_token_ms is None:
            self.first_token_ms = now
        if answer and self.first_answer_ms is None:
            self.first_answer_ms = now
        self.thinking_chars += len(thinking)
        self.answer_chars += len(answer)
        if line.get("done") is True:
            self.last = line


def _text(message: Any, name: str) -> str:
    value = message.get(name) if isinstance(message, dict) else None
    return value if isinstance(value, str) else ""


def _elapsed(started: float) -> float:
    return round((time.monotonic() - started) * 1000, 1)


def _count(line: Mapping[str, Any], name: str) -> int | None:
    value = line.get(name)
    return value if isinstance(value, int) and not isinstance(value, bool) else None


def _millis(line: Mapping[str, Any], name: str) -> float | None:
    value = _count(line, name)
    return None if value is None else round(value / 1_000_000, 1)


def error_kind(message: str) -> str:
    """Ollama's errors name files and sizes of the machine, so only their kind is recorded."""
    lowered = message.lower()
    for kind, words in (
        ("memory", ("memory",)),
        ("not found", ("not found", "does not exist")),
        ("runner", ("runner",)),
    ):
        if any(word in lowered for word in words):
            return kind
    return "other"


class Relay:
    """Serves one execution, from ``start`` to ``stop``."""

    def __init__(
        self, settings: RelaySettings, listen: Address, ollama: Address, folder: Path
    ) -> None:
        self.settings = settings
        self._ollama = ollama
        self._bodies = private_folder(folder / "bodies")
        self._journal = Journal(folder / "calls.jsonl")
        self._lock = threading.Lock()
        self._stopping = threading.Event()
        self._numbers = 0
        self._others: Mapping[bool, set[int]] = {False: set(), True: set()}
        """The recorded ones that did not go to the model. Apart, what makes this one invalid."""
        self._steps: Counter[str] = Counter()
        self.records: list[CallRecord] = []
        self.answered: Callable[[CallRecord], None] = lambda _: None
        """Called after each request that went to the model, once it is recorded. The product
        already has the answer, and does not wait for this. ``stop`` does."""
        self._server = LocalServer(listen, self.serve)

    @property
    def url(self) -> str:
        """Where the relay answers, when it listens on a port."""
        return self._server.url

    def start(self) -> None:
        self._server.start()

    def stop(self) -> None:
        """Nothing of an execution is recorded after this returns."""
        self._stopping.set()
        self._server.stop()

    def __enter__(self) -> "Relay":
        self.start()
        return self

    def __exit__(self, *_: object) -> None:
        self.stop()

    # ---------- one request ----------

    def serve(self, client: Client) -> None:
        record = self._new_record(client.route)
        record.from_engine = client.headers.get("User-Agent", "").startswith(ENGINE_CLIENT)
        started = time.monotonic()
        try:
            self._forward(client, record, started)
        except RefusedError as refused:
            record.refusal = str(refused)
            record.status = refused.status
            with contextlib.suppress(OSError):
                client.answer_json(refused.status, {"error": f"refused by the relay: {refused}"})
        finally:
            record.wall_ms = _elapsed(started)
            self._keep(record)
        if record.route == CHAT and record.ended != "refused":
            self.answered(record)

    def _forward(self, client: Client, record: CallRecord, started: float) -> None:
        if record.route not in ROUTES:
            record.route = "other"  # the path is text of the zone: it is not published
            raise RefusedError("route not allowed", 404)
        body = client.body()
        record.request_in_sha256 = sha256(body)
        sent = body
        if record.route == CHAT:
            try:
                call, step = self._identify(body, record)
            except RefusedError:
                if self._recorded(record):
                    self._write(record, "refused.json", body)
                raise
            self._write(record, "request.json", body)
            sent = self._to_model(body, call, step, record)
            if sent != body:
                self._write(record, "sent.json", sent)
        elif record.route == SHOW:
            self._check_model(body)
        elif body:
            raise RefusedError("this route has no body")
        self._exchange(client, record, sent, started)

    def _identify(self, body: bytes, record: CallRecord) -> tuple[EngineCall, int]:
        try:
            call = read_call(body, self.settings.prompts)
        except NotAnEngineCallError as error:
            raise RefusedError(str(error)) from None
        if call.model != self.settings.model:
            raise RefusedError("another model")
        with self._lock:
            if call.attempt == 1:
                self._steps[call.agent] += 1
            step = self._steps[call.agent]
        record.agent, record.step = call.agent, step
        record.attempt, record.last_step = call.attempt, call.last_step
        record.prompt, record.prompt_sha256 = call.prompt, call.prompt_sha256
        record.schema, record.schema_sha256 = call.schema, call.schema_sha256
        record.options, record.comparable_sha256 = call.options, call.sha256
        text = json.dumps(decode(body), ensure_ascii=False)
        record.secrets_seen = [
            name
            for name, secret in self.settings.secrets.items()
            if json.dumps(secret, ensure_ascii=False)[1:-1] in text
        ]
        return call, step

    def _check_model(self, body: bytes) -> None:
        try:
            request = decode(body)
        except (ValueError, RecursionError):
            raise RefusedError("the body is not JSON") from None
        if request != {"model": self.settings.model}:
            raise RefusedError("another model")

    def _to_model(self, body: bytes, call: EngineCall, step: int, record: CallRecord) -> bytes:
        """What is sent to Ollama: the same bytes, unless this is the controlled baseline."""
        control = self.settings.control
        if control is None:
            return body
        record.seed = call_seed(control.execution_seed, call.agent, step, call.attempt)
        sent, record.changes = controlled(
            body, call, record.seed, disable_thinking=control.disable_thinking
        )
        return sent

    def _to_product(self, chunk: bytes) -> bytes:
        """What is sent back to the engine: always the same bytes, in both baselines. The tests
        break this on purpose, to see that it would be noticed."""
        return chunk

    # ---------- the exchange with Ollama ----------

    def _exchange(self, client: Client, record: CallRecord, sent: bytes, started: float) -> None:
        method, path = record.route.split(" ")
        try:
            connection, upstream = self._connect()
        except OSError:
            record.ended = "unreachable"
            record.status = 502
            with contextlib.suppress(OSError):
                client.answer_json(502, {"error": NOBODY})
            return
        done = threading.Event()
        gone = threading.Event()
        watcher = threading.Thread(
            target=_watch, args=(client.connection, upstream, done, gone), daemon=True
        )
        answer = _Answer(started)
        kept = bytearray()
        with self._server.tracked(upstream):
            watcher.start()
            try:
                headers = {"Content-Type": JSON_TYPE} if sent else {}
                connection.request(method, path, body=sent or None, headers=headers)
                record.request_out_sha256 = sha256(sent)
                response = connection.getresponse()
                record.status = response.status
                self._pass_on(client, record, response, answer, kept)
                record.ended = "complete"
            except (ClientGoneError, OSError, http.client.HTTPException) as error:
                if self._stopping.is_set():
                    # Both sides were closed here, so neither of them is to blame.
                    record.ended = "stopped"
                elif gone.is_set() or isinstance(error, ClientGoneError):
                    record.ended = "client_closed"
                else:
                    record.ended = "cut"
            finally:
                done.set()
                connection.close()
                watcher.join()
        if record.route == CHAT:
            self._write(record, "response.ndjson", bytes(kept))
            _measure(record, answer)

    def _connect(self) -> tuple[http.client.HTTPConnection, socket.socket]:
        connection = connect(self._ollama, CONNECT_SECONDS)
        upstream: socket.socket = connection.sock
        # No limit of its own from here on: the engine has one, and a shorter one here would show
        # up as a failure of the model.
        upstream.settimeout(None)
        return connection, upstream

    def _pass_on(
        self,
        client: Client,
        record: CallRecord,
        response: http.client.HTTPResponse,
        answer: _Answer,
        kept: bytearray,
    ) -> None:
        entered = hashlib.sha256()
        left = hashlib.sha256()
        whole = False
        client.start_stream(response.status, response.headers.get_content_type())
        try:
            while chunk := response.read1(READ_SIZE):
                entered.update(chunk)
                kept += chunk
                if len(kept) > MAX_RESPONSE:
                    raise http.client.HTTPException("the answer is too large")
                answer.feed(chunk)
                passed = self._to_product(chunk)
                client.write_stream(passed)
                left.update(passed)
                whole = answer.last is not None
            client.end_stream()
            answer.finish()
        except (ClientGoneError, OSError, http.client.HTTPException):
            # The engine reads up to the last line and leaves, maybe before the stream ends. It has
            # the whole answer, and what happens to the connections from then on changes nothing.
            if not whole:
                raise
        record.response_in_sha256 = entered.hexdigest()
        record.response_out_sha256 = left.hexdigest()

    # ---------- the record ----------

    def _new_record(self, route: str) -> CallRecord:
        with self._lock:
            self._numbers += 1
            return CallRecord(
                number=self._numbers,
                route=route,
                started_at=datetime.now(UTC).isoformat(timespec="milliseconds"),
            )

    def _recorded(self, record: CallRecord) -> bool:
        """Whether a request that did not go to the model is one of those that are recorded.

        It is counted before anything of it is written, because others come at the same time. What
        makes the execution invalid is counted apart: a flood of the rest may not hide it.
        """
        with self._lock:
            recorded = self._others[_engine_was_refused(record)]
            if len(recorded) < MAX_OTHERS:
                recorded.add(record.number)
            return record.number in recorded

    def _write(self, record: CallRecord, name: str, data: bytes) -> None:
        write_private(self._bodies / f"{record.number:04d}.{name}", data)

    def _keep(self, record: CallRecord) -> None:
        went_to_the_model = record.route == CHAT and record.ended != "refused"
        if not went_to_the_model and not self._recorded(record):
            return
        with self._lock:
            self.records.append(record)
        self._journal.append(record.published())


def _measure(record: CallRecord, answer: _Answer) -> None:
    record.first_token_ms = answer.first_token_ms
    record.first_answer_ms = answer.first_answer_ms
    record.thinking_chars = answer.thinking_chars
    record.answer_chars = answer.answer_chars
    if answer.error is not None:
        record.error = error_kind(answer.error)
    if record.ended != "complete":
        return
    if answer.error is not None or record.status != 200:
        record.ended = "error"
        record.error = record.error or "other"
        return
    if answer.last is None:
        record.ended = "cut"
        return
    last = answer.last
    record.done_reason = _text(last, "done_reason") or None
    record.prompt_tokens = _count(last, "prompt_eval_count")
    record.cached_tokens = _count(last, "prompt_eval_cached_count")
    record.output_tokens = _count(last, "eval_count")
    record.load_ms = _millis(last, "load_duration")
    record.prompt_ms = _millis(last, "prompt_eval_duration")
    record.output_ms = _millis(last, "eval_duration")
    record.total_ms = _millis(last, "total_duration")


def _watch(
    client: socket.socket, upstream: socket.socket, done: threading.Event, gone: threading.Event
) -> None:
    """Stops the model when the engine gives up on the answer.

    While the model reads the prompt nothing is written, so a client that left would go unnoticed
    for minutes and the model would keep the next call waiting.
    """
    while not done.is_set():
        readable, _, _ = select.select([client], [], [], 0.05)
        if not readable:
            continue
        try:
            left = client.recv(1, socket.MSG_PEEK) == b""
        except OSError:
            left = True
        if left:
            gone.set()
            cut(upstream)
        return


# ---------- what makes an execution invalid ----------


def _engine_was_refused(record: CallRecord) -> bool:
    """The evaluator is out of date with the product, or the product used another model."""
    return record.ended == "refused" and record.from_engine


def problems(records: Sequence[CallRecord], *, controls: bool) -> list[str]:
    """What the relay saw that makes the execution invalid. Empty is what it should be.

    An answer that went wrong is not a problem here: that is a result, or an interruption. Neither
    is a secret that reached the model, which is a defect of the product and is in ``secrets_seen``.
    """
    found = []
    for record in records:
        if _engine_was_refused(record):
            found.append(f"call {record.number}: a request of the engine was refused")
    chats = [record for record in records if record.route == CHAT and record.ended != "refused"]
    for record in chats:
        name = f"call {record.number}"
        if controls != bool(record.changes) or controls != (record.seed is not None):
            found.append(f"{name}: not in the mode of the execution")
        if not controls and record.request_out_sha256 not in (None, record.request_in_sha256):
            found.append(f"{name}: the request changed on the way")
        if record.response_in_sha256 != record.response_out_sha256:
            found.append(f"{name}: the answer changed on the way")
    if chats and chats[0].ended == "complete":
        if chats[0].cached_tokens is None:
            found.append("the first call does not say how many tokens came from the cache")
        elif chats[0].cached_tokens > 0:
            found.append("the first call used tokens of an earlier prompt")
    return found
