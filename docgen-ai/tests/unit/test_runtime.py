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


def test_the_ollama_address_defaults_to_loopback() -> None:
    line = b'{"token": "' + TOKEN.encode() + b'"}\n'

    assert runtime.read_handshake(io.BytesIO(line)).ollama_url == "http://127.0.0.1:11434"


@pytest.mark.parametrize(
    "url", ["http://10.0.0.5:11434", "http://ollama.example.com", "https://127.0.0.1:11434"]
)
def test_an_ollama_address_outside_loopback_is_refused(url: str) -> None:
    stdout = io.StringIO()
    line = json.dumps({"token": TOKEN, "ollama_url": url}).encode() + b"\n"

    code = runtime.main(stdin=io.BytesIO(line), stdout=stdout)

    assert code == 2
    assert json.loads(stdout.getvalue())["code"] == "VALIDATION_ERROR"


def test_unknown_arguments_are_refused() -> None:
    stdout = io.StringIO()
    line = b'{"token": "' + TOKEN.encode() + b'"}\n'

    code = runtime.main(stdin=io.BytesIO(line), stdout=stdout, argv=["--debug"])

    assert code == 2
    assert json.loads(stdout.getvalue())["event"] == "failed"


def test_the_provider_is_ollama_unless_the_fake_is_asked_for() -> None:
    handshake = runtime.read_handshake(
        io.BytesIO(b'{"token": "' + TOKEN.encode() + b'", "ollama_url": "http://[::1]:9999"}\n')
    )

    assert runtime.make_provider(handshake, fake=False).name == "ollama"
    assert runtime.make_provider(handshake, fake=True).name == "fake"
