"""Runs the pipelines against a real Ollama (Phase 05, acceptance criterion 4).

Manual and outside the default run and the CI: ``uv run pytest -m ollama``. Needs Ollama on
127.0.0.1:11434 (or ``DOCGEN_OLLAMA_URL``) with the model ``DOCGEN_OLLAMA_MODEL`` installed.
Results are printed so that they can be recorded in the Phase 05 report.
"""

import json
import os
import secrets
import uuid
from collections.abc import Iterator
from typing import Any

import pytest
from fastapi.testclient import TestClient

from docgen_ai.api import create_app
from docgen_ai.providers.ollama import OllamaProvider
from tests.conftest import TEST_HOST

pytestmark = pytest.mark.ollama

MODEL = os.environ.get("DOCGEN_OLLAMA_MODEL", "qwen2.5-coder:1.5b")
URL = os.environ.get("DOCGEN_OLLAMA_URL", "http://127.0.0.1:11434")
SAMPLE = {
    "files": [
        {
            "path": "pom.xml",
            "content": "<project><groupId>org.example</groupId><artifactId>todo</artifactId>"
            "<version>1.0.0</version><dependencies><dependency><groupId>"
            "org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId>"
            "</dependency></dependencies></project>",
        },
        {
            "path": "src/main/java/org/example/TodoController.java",
            "content": "package org.example;\n\n@RestController\nclass TodoController {\n"
            '  @GetMapping("/todos") List<Todo> all() { return repository.findAll(); }\n}\n',
        },
    ]
}


@pytest.fixture
def client() -> Iterator[TestClient]:
    token = secrets.token_hex(32)
    app = create_app(token=token, allowed_host=TEST_HOST, provider=OllamaProvider(URL))
    with TestClient(app, headers={"Authorization": f"Bearer {token}"}) as test_client:
        yield test_client


def run(client: TestClient, path: str, body: dict[str, Any]) -> dict[str, Any]:
    response = client.post(path, json={"operation_id": str(uuid.uuid4()), "model": MODEL, **body})
    events = [json.loads(line) for line in response.text.splitlines() if line]
    last: dict[str, Any] = events[-1]
    print(json.dumps(last, indent=2, ensure_ascii=False))
    assert last["type"] == "result", last
    return last


def test_health_and_models(client: TestClient) -> None:
    health = client.get("/v1/health").json()
    models = client.get("/v1/models").json()
    print(health, [m["name"] for m in models["models"]])

    assert health["status"] == "ok"
    assert any(m["name"] == MODEL for m in models["models"])


def test_inference_test(client: TestClient) -> None:
    result = run(client, "/v1/pipelines/inference-test", {})

    assert result["payload"]["metrics"]["total_duration_ms"] > 0


def test_code_analysis(client: TestClient) -> None:
    run(client, "/v1/pipelines/code-analysis", {"project_name": "todo", "context": SAMPLE})


def test_readme(client: TestClient) -> None:
    run(
        client,
        "/v1/pipelines/documents",
        {"kind": "readme", "project_name": "todo", "context": SAMPLE},
    )


def test_chat(client: TestClient) -> None:
    run(
        client,
        "/v1/pipelines/chat",
        {
            "messages": [{"role": "user", "content": "What does this project do?"}],
            "context": SAMPLE,
        },
    )
