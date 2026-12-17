"""Process runtime: handshake with the Java application, loopback server, exit on stdin EOF.

Protocol (contracts/engine-api/v1/handshake.md):
1. Java writes one JSON line with the token to stdin and keeps stdin open.
2. The engine binds 127.0.0.1 on a port chosen by the operating system and, once the server is
   accepting requests, writes one ``ready`` JSON line as the first stdout line (or one
   ``failed`` line and exits non-zero).
3. EOF on stdin means the Java process is gone: the engine shuts down.

Logs go to stderr. The token is never logged, never put in argv and never put in the environment.

The model provider is Ollama at the handshake's ``ollama_url`` (loopback only, D-23). The
``--fake-provider`` argument replaces it with the fake provider; the Java end-to-end tests use it
to drive every pipeline without a model.
"""

import asyncio
import contextlib
import logging
import os
import socket
import sys
import threading
from collections.abc import Callable, Sequence
from typing import BinaryIO, TextIO

import uvicorn
from pydantic import ValidationError

from docgen_ai import CONTRACT_VERSION, ENGINE_VERSION
from docgen_ai.api import create_app
from docgen_ai.contract import ErrorCode, HandshakeFailed, HandshakeInput, HandshakeReady, to_json
from docgen_ai.operations import OperationRegistry
from docgen_ai.providers.base import ModelProvider
from docgen_ai.providers.fake import FakeProvider
from docgen_ai.providers.ollama import OllamaProvider

log = logging.getLogger("docgen_ai")

LOOPBACK = "127.0.0.1"
MAX_HANDSHAKE_LINE = 4096
GRACEFUL_SHUTDOWN_SECONDS = 5


class HandshakeError(Exception):
    def __init__(self, code: ErrorCode, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


FAKE_PROVIDER_FLAG = "--fake-provider"


def read_token(stdin: BinaryIO) -> str:
    return read_handshake(stdin).token


def read_handshake(stdin: BinaryIO) -> HandshakeInput:
    """Reads and validates the first stdin line; the token itself never appears in an error."""
    line = stdin.readline(MAX_HANDSHAKE_LINE + 1)
    if not line:
        raise HandshakeError(ErrorCode.VALIDATION_ERROR, "stdin closed before the handshake")
    if len(line) > MAX_HANDSHAKE_LINE or not line.endswith(b"\n"):
        raise HandshakeError(ErrorCode.VALIDATION_ERROR, "handshake line too long or unterminated")
    try:
        return HandshakeInput.model_validate_json(line)
    except ValidationError:
        raise HandshakeError(
            ErrorCode.VALIDATION_ERROR, "handshake input does not match HandshakeInput"
        ) from None


def bind_loopback() -> socket.socket:
    """A listening TCP socket on 127.0.0.1 with a port chosen by the operating system."""
    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    try:
        sock.bind((LOOPBACK, 0))
        sock.listen(64)
    except OSError:
        sock.close()
        raise
    return sock


def _write_line(stdout: TextIO, line: str) -> None:
    stdout.write(line + "\n")
    stdout.flush()


class StartupError(Exception):
    """The server could not start; nothing but this error is reported on stdout."""


def make_provider(handshake: HandshakeInput, fake: bool) -> ModelProvider:
    if fake:
        return FakeProvider()
    return OllamaProvider(handshake.ollama_url)


async def serve(
    handshake: HandshakeInput,
    sock: socket.socket,
    stdin: BinaryIO,
    stdout: TextIO,
    fake_provider: bool = False,
) -> None:
    port = sock.getsockname()[1]
    provider = make_provider(handshake, fake_provider)
    try:
        serving, request_shutdown = await _start(handshake.token, sock, provider)
    except Exception as error:
        await provider.aclose()
        raise StartupError(type(error).__name__) from error

    ready = HandshakeReady(
        port=port, engine_version=ENGINE_VERSION, contract_version=CONTRACT_VERSION
    )
    _write_line(stdout, to_json(ready))
    log.info(
        "engine %s ready on %s:%s (contract %s)", ENGINE_VERSION, LOOPBACK, port, CONTRACT_VERSION
    )

    loop = asyncio.get_running_loop()

    stdin_fd = stdin.fileno()

    def watch_stdin() -> None:
        # Anything after the handshake line is ignored; only EOF matters. The raw descriptor is
        # read, not the buffered stream: a daemon thread blocked inside a BufferedReader holds its
        # lock and makes the interpreter abort at exit when shutdown comes from the HTTP route.
        # A read error means the pipe to the Java application is broken: the engine shuts down as
        # it does on EOF, so it is never left running without its parent.
        try:
            while os.read(stdin_fd, 4096):
                pass
            log.info("stdin closed: the Java application is gone, shutting down")
        except OSError as error:
            log.warning("stdin unreadable (%s): shutting down", type(error).__name__)
        finally:
            with contextlib.suppress(RuntimeError):  # the loop may already be closed
                loop.call_soon_threadsafe(request_shutdown)

    threading.Thread(target=watch_stdin, name="stdin-eof-watcher", daemon=True).start()
    try:
        await serving
    finally:
        await provider.aclose()


async def _start(
    token: str, sock: socket.socket, provider: ModelProvider
) -> tuple["asyncio.Task[None]", Callable[[], None]]:
    """Starts the server on ``sock`` and returns once it accepts requests."""
    port = sock.getsockname()[1]
    registry = OperationRegistry()
    server: uvicorn.Server | None = None

    def request_shutdown() -> None:
        registry.cancel_all()
        if server is not None:
            server.should_exit = True

    app = create_app(
        token=token,
        allowed_host=f"{LOOPBACK}:{port}",
        registry=registry,
        request_shutdown=request_shutdown,
        provider=provider,
    )
    config = uvicorn.Config(
        app,
        http="h11",
        ws="none",
        loop="asyncio",
        lifespan="off",
        log_config=None,
        access_log=False,
        server_header=False,
        date_header=False,
        proxy_headers=False,
        timeout_graceful_shutdown=GRACEFUL_SHUTDOWN_SECONDS,
    )
    server = uvicorn.Server(config)
    serving = asyncio.create_task(server.serve(sockets=[sock]))
    while not server.started:
        if serving.done():
            await serving  # re-raises the startup failure
            raise RuntimeError("server stopped during startup")
        await asyncio.sleep(0.01)
    return serving, request_shutdown


def main(
    stdin: BinaryIO | None = None,
    stdout: TextIO | None = None,
    argv: Sequence[str] | None = None,
) -> int:
    logging.basicConfig(
        level=logging.INFO,
        stream=sys.stderr,
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
    )
    stdin = stdin or sys.stdin.buffer
    stdout = stdout or sys.stdout
    arguments = list(argv or ())
    unknown = [argument for argument in arguments if argument != FAKE_PROVIDER_FLAG]
    if unknown:
        message = "unknown argument; only --fake-provider is accepted"
        _write_line(
            stdout, to_json(HandshakeFailed(code=ErrorCode.VALIDATION_ERROR, message=message))
        )
        return 2
    fake_provider = FAKE_PROVIDER_FLAG in arguments
    try:
        handshake = read_handshake(stdin)
        sock = bind_loopback()
    except HandshakeError as error:
        _write_line(stdout, to_json(HandshakeFailed(code=error.code, message=error.message)))
        return 2
    except OSError as error:
        message = f"could not bind to {LOOPBACK}: {error.strerror or type(error).__name__}"
        _write_line(
            stdout, to_json(HandshakeFailed(code=ErrorCode.INTERNAL_ERROR, message=message))
        )
        return 3
    try:
        if fake_provider:
            log.warning("using the fake model provider: no model will be called")
        asyncio.run(serve(handshake, sock, stdin, stdout, fake_provider))
    except StartupError as error:
        log.error("engine could not start", exc_info=error.__cause__)
        message = f"server could not start: {error}"
        _write_line(
            stdout, to_json(HandshakeFailed(code=ErrorCode.INTERNAL_ERROR, message=message))
        )
        return 4
    finally:
        sock.close()
    log.info("engine stopped")
    return 0
