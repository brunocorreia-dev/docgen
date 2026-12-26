"""What DocGen asks of its agents is kept as it was asked, with nothing of who recorded it."""

import dataclasses
import json
import os
import shutil
import sys
import sysconfig
from pathlib import Path
from typing import Any

import pytest
from conftest import CHECKOUT
from docgen_eval import recording
from docgen_eval.case import load_all
from docgen_eval.product import Product
from docgen_eval.recorder import Recorder
from docgen_eval.recording import PYTHON, Asked, Engine, RecordingError, chosen, record_steps
from docgen_eval.steps import STANDS_FOR, StepCase, load_steps
from fastapi import FastAPI, Request
from fastapi.testclient import TestClient

STEPS = load_steps(load_all())
PLANNER = STEPS["planner-py-validation"]
DEBUGGER = STEPS["debugger-py-validation"]


def test_the_recorder_keeps_the_body_and_changes_nothing(tmp_path: Path) -> None:
    engine = FastAPI()
    heard: list[tuple[bytes, str | None]] = []

    @engine.post("/{path:path}")
    async def _(request: Request) -> dict[str, str]:
        heard.append((await request.body(), request.headers.get("authorization")))
        return {"answer": request.url.path}

    client = TestClient(Recorder(engine, tmp_path), headers={"Authorization": "Bearer a-token"})
    body = b'{"request": "' + b"x" * 200_000 + b'"}'
    for path in ("/v1/agents/planner/step", "/v1/models", "/v1/agents/memory/notes"):
        assert client.post(path, content=body).json() == {"answer": path}
    assert heard == [(body, "Bearer a-token")] * 3

    # Only what the agents were asked, in order, and never a header.
    files = sorted(tmp_path.iterdir())
    assert [file.name for file in files] == ["0001.planner.json", "0002.memory.json"]
    assert {file.read_bytes() for file in files} == {body}


def test_the_request_with_every_file_is_the_last_one() -> None:
    asked = [
        Asked("planner", {"operation_id": "1", "model": "m", "context": []}),
        Asked("planner", {"operation_id": "2", "model": "m", "context": ["a file"]}),
        Asked("executor", {"operation_id": "3", "model": "m", "context": []}),
    ]
    assert chosen(PLANNER, asked) == {"request": {"context": ["a file"]}}


@pytest.mark.parametrize(
    ("step", "asked", "reason"),
    [
        (PLANNER, [Asked("executor", {})], "did not ask the planner"),
        # The words that stand for the ones of the model are how its correction is asked for.
        (
            DEBUGGER,
            [Asked("debugger", {}), Asked("executor", {"title": STANDS_FOR["title"]})],
            "did not send the correction to the executor",
        ),
    ],
)
def test_a_task_that_went_another_way_is_not_recorded(
    step: StepCase, asked: list[Asked], reason: str
) -> None:
    with pytest.raises(RecordingError, match=reason):
        chosen(step, asked)


@pytest.mark.parametrize("personal", [True, False])
def test_the_engine_runs_with_the_python_of_its_packages(
    personal: bool, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Of the ones of this machine, it is the only one they are sure to work with."""
    installed, packages, checkout = (tmp_path / name for name in ("python", "packages", "checkout"))
    for file in (installed / PYTHON, packages / "a.py", checkout / "docgen-ai/src/b.py"):
        file.parent.mkdir(parents=True)
        file.touch(mode=0o700)
    monkeypatch.setattr(sys, "base_prefix", str(installed))
    monkeypatch.setattr(sysconfig, "get_path", lambda name: str(packages))
    monkeypatch.setattr(recording, "is_personal", lambda path: personal)

    engine = Engine.of(checkout, tmp_path / "engine")
    assert (engine.packages / "a.py").exists()
    assert (engine.sources / "b.py").exists()
    # A copy is for the user of the zone to run too.
    assert os.access(engine.python / PYTHON, os.X_OK)
    assert (engine.python == installed) is not personal
    assert ((engine.python / PYTHON).stat().st_mode & 0o777 == 0o755) is personal


@pytest.mark.zones
@pytest.mark.product
def test_a_step_is_recorded_from_a_task_of_docgen(product: Product, tmp_path: Path) -> None:
    folder = tmp_path / "step"
    shutil.copytree(DEBUGGER.folder, folder)
    before = {name: (folder / f"{name}.json").read_bytes() for name in ("request", "correction")}
    for name in before:
        (folder / f"{name}.json").unlink()
    engine = Engine.of(CHECKOUT, tmp_path / "engine")
    said: list[str] = []
    record_steps(
        [dataclasses.replace(DEBUGGER, folder=folder)],
        product,
        engine,
        tmp_path / "tasks",
        watch=said.append,
    )
    assert said == [DEBUGGER.id]
    for name, recorded in before.items():
        now: dict[str, Any] = json.loads((folder / f"{name}.json").read_bytes())
        then: dict[str, Any] = json.loads(recorded)
        assert now.keys() == then.keys()
        assert now["request"] == then["request"]
        text = json.dumps(now)
        assert str(tmp_path) not in text
        assert "Bearer" not in text
