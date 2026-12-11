import secrets
from collections.abc import Iterator
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from docgen_ai.api import create_app
from docgen_ai.operations import OperationRegistry
from docgen_ai.providers.fake import FakeProvider

CONTRACT_DIR = Path(__file__).resolve().parents[2] / "contracts" / "engine-api" / "v1"
EXAMPLES = CONTRACT_DIR / "examples"
# TestClient sends "Host: testserver"; the real engine only accepts 127.0.0.1:<port>.
TEST_HOST = "testserver"


@pytest.fixture
def token() -> str:
    return secrets.token_hex(32)


@pytest.fixture
def registry() -> OperationRegistry:
    return OperationRegistry()


@pytest.fixture
def provider() -> FakeProvider:
    return FakeProvider()


@pytest.fixture
def shutdown_requests() -> list[bool]:
    return []


@pytest.fixture
def client(
    token: str,
    registry: OperationRegistry,
    shutdown_requests: list[bool],
    provider: FakeProvider,
) -> Iterator[TestClient]:
    app = create_app(
        token=token,
        allowed_host=TEST_HOST,
        registry=registry,
        request_shutdown=lambda: shutdown_requests.append(True),
        provider=provider,
    )
    with TestClient(app, headers={"Authorization": f"Bearer {token}"}) as test_client:
        yield test_client


@pytest.fixture
def anyio_backend() -> str:
    """Async tests run on asyncio (the engine's loop) through AnyIO's pytest plugin."""
    return "asyncio"
