import io
import json

import pytest

from docgen_ai import runtime
from docgen_ai.contract import ErrorCode

TOKEN = "ab" * 32


def test_the_token_is_read_from_the_first_line() -> None:
    assert runtime.read_token(io.BytesIO(b'{"token": "' + TOKEN.encode() + b'"}\nmore')) == TOKEN


@pytest.mark.parametrize(
    "line",
    [
        b"",
        b'{"token": "' + TOKEN.encode() + b'"}',  # unterminated
        b'{"token": "short"}\n',
        b'{"token": "' + TOKEN.upper().encode() + b'"}\n',
        b'{"token": "' + TOKEN.encode() + b'", "extra": 1}\n',
        b"not json\n",
        b"x" * (runtime.MAX_HANDSHAKE_LINE + 10) + b"\n",
    ],
)
def test_an_invalid_handshake_is_refused_without_echoing_it(line: bytes) -> None:
    with pytest.raises(runtime.HandshakeError) as refused:
        runtime.read_token(io.BytesIO(line))

    assert refused.value.code == ErrorCode.VALIDATION_ERROR
    assert "short" not in refused.value.message
    assert TOKEN not in refused.value.message.lower()


def test_the_socket_listens_on_loopback_only() -> None:
    sock = runtime.bind_loopback()
    try:
        host, port = sock.getsockname()
    finally:
        sock.close()

    assert host == "127.0.0.1"
    assert port > 0


def test_main_reports_a_failed_handshake_on_stdout() -> None:
    stdout = io.StringIO()

    code = runtime.main(stdin=io.BytesIO(b"garbage\n"), stdout=stdout)

    assert code == 2
    failed = json.loads(stdout.getvalue())
    assert failed["event"] == "failed"
    assert failed["code"] == "VALIDATION_ERROR"
