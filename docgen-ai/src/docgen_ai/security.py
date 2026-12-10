"""Guard in front of every route: Host, bearer token and body size (contract engine-api v1).

It is plain ASGI, so it runs before routing and before any body is parsed, and no route can be
reached without passing it. Checks, in order: the Host header must be exactly
``127.0.0.1:<port>`` (DNS rebinding), the bearer token must match (constant-time comparison),
and the body may not exceed 1 MiB.
"""

import hmac

from starlette.types import ASGIApp, Message, Receive, Scope, Send

from docgen_ai.contract import ErrorBody, ErrorCode, ErrorResponse, to_json

MAX_BODY_BYTES = 1024 * 1024


class SecurityGuard:
    def __init__(self, app: ASGIApp, *, token: str, allowed_host: str) -> None:
        self._app = app
        self._expected_authorization = f"Bearer {token}".encode("ascii")
        self._allowed_host = allowed_host.encode("ascii")

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self._app(scope, receive, send)
            return
        headers = _headers(scope)
        if headers.get(b"host") != self._allowed_host:
            await _reject(send, 400, ErrorCode.INVALID_HOST, "invalid Host header")
            return
        authorization = headers.get(b"authorization", b"")
        if not hmac.compare_digest(authorization, self._expected_authorization):
            await _reject(
                send,
                401,
                ErrorCode.UNAUTHORIZED,
                "missing or invalid bearer token",
                extra_headers=[(b"www-authenticate", b"Bearer")],
            )
            return
        declared = headers.get(b"content-length")
        if declared is not None and (not declared.isdigit() or int(declared) > MAX_BODY_BYTES):
            await _reject(send, 413, ErrorCode.VALIDATION_ERROR, "request body too large")
            return

        # Bodies without Content-Length (chunked) are counted as they arrive. Past the limit the
        # app is told the client disconnected, its reply is dropped and the guard answers 413.
        received = 0
        too_large = False
        started = False

        async def limited_receive() -> Message:
            nonlocal received, too_large
            if too_large:
                return {"type": "http.disconnect"}
            message = await receive()
            if message["type"] == "http.request":
                received += len(message.get("body", b""))
                if received > MAX_BODY_BYTES:
                    too_large = True
                    return {"type": "http.disconnect"}
            return message

        async def guarded_send(message: Message) -> None:
            nonlocal started
            if too_large and not started:
                return
            if message["type"] == "http.response.start":
                started = True
            await send(message)

        await self._app(scope, limited_receive, guarded_send)
        if too_large and not started:
            await _reject(send, 413, ErrorCode.VALIDATION_ERROR, "request body too large")


def _headers(scope: Scope) -> dict[bytes, bytes]:
    """Header names are lower case in ASGI. A repeated header keeps its first value."""
    found: dict[bytes, bytes] = {}
    for name, value in scope["headers"]:
        found.setdefault(name, value)
    return found


async def _reject(
    send: Send,
    status: int,
    code: ErrorCode,
    message: str,
    extra_headers: list[tuple[bytes, bytes]] | None = None,
) -> None:
    body = to_json(ErrorResponse(error=ErrorBody(code=code, message=message))).encode()
    headers = [
        (b"content-type", b"application/json"),
        (b"content-length", str(len(body)).encode()),
        *(extra_headers or []),
    ]
    await send({"type": "http.response.start", "status": status, "headers": headers})
    await send({"type": "http.response.body", "body": body})
