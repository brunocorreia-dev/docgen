"""A small HTTP server on loopback or on a Unix socket, for the relay and the scripted Ollama."""

import contextlib
import http.client
import json
import os
import socket
import socketserver
import threading
from collections.abc import Callable, Iterator, Mapping
from http.server import BaseHTTPRequestHandler
from pathlib import Path
from typing import Any

LOOPBACK = "127.0.0.1"
JSON_TYPE = "application/json"
MAX_REQUEST = 8 * 1024 * 1024

type Address = tuple[str, int] | Path
"""A port on loopback, or a Unix socket."""


@contextlib.contextmanager
def short_name(path: Path) -> Iterator[str]:
    """Another name for a Unix socket: the system refuses one longer than 107 bytes, and the
    folder of the evaluator may be anywhere."""
    folder = os.open(path.parent, os.O_PATH | os.O_DIRECTORY)
    try:
        yield f"/proc/self/fd/{folder}/{path.name}"
    finally:
        os.close(folder)


class RefusedError(Exception):
    """A request that is not answered. The message is fixed text, never part of the request."""

    def __init__(self, reason: str, status: int = 403) -> None:
        super().__init__(reason)
        self.status = status


class ClientGoneError(Exception):
    """The client closed the connection before the end of the answer."""


class Client(BaseHTTPRequestHandler):
    """One request and its answer.

    There is one request per connection. The end of the connection is then the end of the request,
    and no side can close a connection that the other is about to use again.
    """

    protocol_version = "HTTP/1.1"
    server: "_TcpServer | _UnixServer"

    def log_message(self, format: str, *args: Any) -> None:
        """Whoever uses the server keeps its own record."""

    def handle(self) -> None:
        with self.server.owner.tracked(self.connection), contextlib.suppress(OSError):
            super().handle()

    def _serve(self) -> None:
        self.close_connection = True
        self.server.owner.serve(self)

    do_GET = do_POST = do_DELETE = do_PUT = do_PATCH = do_HEAD = do_OPTIONS = _serve

    @property
    def route(self) -> str:
        return f"{self.command} {self.path}"

    def body(self) -> bytes:
        if self.headers.get("Transfer-Encoding"):
            raise RefusedError("chunked request", 411)
        length = self.headers.get("Content-Length", "0")
        if not (length.isascii() and length.isdecimal()):
            raise RefusedError("bad length", 400)
        if int(length) > MAX_REQUEST:
            raise RefusedError("the request is too large", 413)
        data = self.rfile.read(int(length))
        if len(data) != int(length):
            raise RefusedError("the request was cut", 400)
        return data

    def answer_json(self, status: int, value: Mapping[str, Any]) -> None:
        data = json.dumps(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", JSON_TYPE)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)

    def start_stream(self, status: int, content_type: str) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Transfer-Encoding", "chunked")
        self.send_header("Connection", "close")
        self._send(self.end_headers)

    def write_stream(self, data: bytes) -> None:
        self._send(lambda: self.wfile.write(b"%x\r\n%b\r\n" % (len(data), data)))

    def end_stream(self) -> None:
        self._send(lambda: self.wfile.write(b"0\r\n\r\n"))

    @staticmethod
    def _send(write: Callable[[], object]) -> None:
        try:
            write()
        except OSError:
            raise ClientGoneError from None


class _TcpServer(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    owner: "LocalServer"


class _UnixServer(socketserver.ThreadingUnixStreamServer):
    owner: "LocalServer"

    def get_request(self) -> tuple[Any, Any]:
        connection, _ = super().get_request()
        return connection, ("unix", 0)  # the handler wants a host and a port


class LocalServer:
    def __init__(self, listen: Address, serve: Callable[[Client], None]) -> None:
        self.serve = serve
        self._listen = listen
        self._lock = threading.Lock()
        self._open: set[socket.socket] = set()
        if isinstance(listen, Path):
            with short_name(listen) as name:
                self._server: _TcpServer | _UnixServer = _UnixServer(name, Client)
        elif listen[0] == LOOPBACK:
            self._server = _TcpServer(listen, Client)
        else:
            raise ValueError("only loopback")
        self._server.owner = self
        self._thread = threading.Thread(
            target=self._server.serve_forever, kwargs={"poll_interval": 0.05}, daemon=True
        )

    @property
    def port(self) -> int:
        """The port it listens on, when it is not a Unix socket."""
        return int(self._server.socket.getsockname()[1])

    @property
    def url(self) -> str:
        return f"http://{LOOPBACK}:{self.port}"

    def start(self) -> None:
        self._thread.start()

    def stop(self) -> None:
        """Ends the requests that are still open, and returns when their threads are done."""
        self._server.shutdown()
        with self._lock:
            still_open = list(self._open)
        for connection in still_open:
            cut(connection)
        self._server.server_close()
        self._thread.join()
        if isinstance(self._listen, Path):
            self._listen.unlink(missing_ok=True)

    @contextlib.contextmanager
    def tracked(self, connection: socket.socket) -> Iterator[None]:
        """While this lasts, ``stop`` ends the connection."""
        with self._lock:
            self._open.add(connection)
        try:
            yield
        finally:
            with self._lock:
                self._open.discard(connection)


def cut(connection: socket.socket) -> None:
    """Wakes up whoever is reading or writing on the connection."""
    with contextlib.suppress(OSError):
        connection.shutdown(socket.SHUT_RDWR)


class _UnixConnection(http.client.HTTPConnection):
    def __init__(self, path: Path, timeout: float) -> None:
        super().__init__("127.0.0.1", 11434, timeout=timeout)
        self._path = path

    def connect(self) -> None:
        self.sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        self.sock.settimeout(self.timeout)
        with short_name(self._path) as name:
            self.sock.connect(name)


def connect(address: Address, timeout: float) -> http.client.HTTPConnection:
    """A connection that is already open to a server on one of these addresses."""
    connection: http.client.HTTPConnection
    if isinstance(address, Path):
        connection = _UnixConnection(address, timeout)
    else:
        host, port = address
        connection = http.client.HTTPConnection(host, port, timeout=timeout)
    connection.connect()
    return connection
