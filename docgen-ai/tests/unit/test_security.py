"""SecurityGuard: Host, token and body size are checked before any route runs."""

import pytest
from fastapi.testclient import TestClient
from starlette.types import Message, Receive, Scope, Send

from docgen_ai.security import MAX_BODY_BYTES, SecurityGuard

ROUTES = [
    ("GET", "/v1/health"),
    ("POST", "/v1/shutdown"),
    ("POST", "/v1/operations/0b7e2a52-6c1d-4f7e-9a3b-2d5c8e1f4a60/cancel"),
    ("POST", "/v1/pipelines/echo"),
    ("GET", "/v1/unknown"),
]


@pytest.mark.parametrize(("method", "path"), ROUTES)
def test_every_route_requires_the_token(client: TestClient, method: str, path: str) -> None:
    response = client.request(method, path, headers={"Authorization": ""})

    assert response.status_code == 401
    assert response.headers["www-authenticate"] == "Bearer"
    assert response.json() == {
        "error": {"code": "UNAUTHORIZED", "message": "missing or invalid bearer token"}
    }


@pytest.mark.parametrize(
    "authorization",
    ["Bearer wrong", "bearer {token}", "Bearer {token} ", "Basic {token}", "{token}"],
)
def test_a_wrong_token_is_refused(client: TestClient, token: str, authorization: str) -> None:
    response = client.get(
        "/v1/health", headers={"Authorization": authorization.format(token=token)}
    )

    assert response.status_code == 401


@pytest.mark.parametrize("host", ["evil.example", "localhost", "127.0.0.1", "testserver:1"])
def test_another_host_header_is_refused(client: TestClient, host: str) -> None:
    response = client.get("/v1/health", headers={"Host": host})

    assert response.status_code == 400
    assert response.json()["error"]["code"] == "INVALID_HOST"


def test_host_is_checked_before_the_token(client: TestClient) -> None:
    response = client.get("/v1/health", headers={"Host": "evil.example", "Authorization": ""})

    assert response.status_code == 400


def test_a_body_over_the_limit_is_refused_before_parsing(client: TestClient) -> None:
    body = b"x" * (MAX_BODY_BYTES + 1)

    response = client.post(
        "/v1/pipelines/echo", content=body, headers={"Content-Type": "application/json"}
    )

    assert response.status_code == 413
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_a_chunked_body_over_the_limit_is_refused(client: TestClient) -> None:
    def chunks():  # type: ignore[no-untyped-def]
        for _ in range(MAX_BODY_BYTES // 65536 + 2):
            yield b"x" * 65536

    response = client.post(
        "/v1/pipelines/echo", content=chunks(), headers={"Content-Type": "application/json"}
    )

    assert response.status_code == 413


def test_no_cors_headers_are_sent(client: TestClient) -> None:
    response = client.get("/v1/health", headers={"Origin": "http://evil.example"})

    assert response.status_code == 200
    assert not any(name.lower().startswith("access-control-") for name in response.headers)


def test_no_documentation_routes_exist(client: TestClient) -> None:
    for path in ["/docs", "/redoc", "/openapi.json"]:
        assert client.get(path).status_code == 404


@pytest.mark.anyio
@pytest.mark.parametrize(
    ("header", "status"), [(b"host", 400), (b"authorization", 401), (b"content-length", 400)]
)
async def test_a_repeated_guarded_header_is_refused(token: str, header: bytes, status: int) -> None:
    """Checked at the ASGI level: HTTP clients merge repeated headers before sending them."""
    reached: list[bool] = []

    async def app(scope: Scope, receive: Receive, send: Send) -> None:
        reached.append(True)

    guard = SecurityGuard(app, token=token, allowed_host="127.0.0.1:1")
    values = {
        b"host": b"127.0.0.1:1",
        b"authorization": f"Bearer {token}".encode(),
        b"content-length": b"0",
    }
    headers = [*values.items(), (header, values[header])]
    sent: list[Message] = []

    async def receive() -> Message:
        return {"type": "http.request", "body": b"", "more_body": False}

    async def send(message: Message) -> None:
        sent.append(message)

    await guard({"type": "http", "headers": headers}, receive, send)

    assert reached == []
    assert sent[0]["status"] == status
