"""The evaluator dies in the middle of an execution (plan, acceptance test 5)."""

import json
import os
import signal
import subprocess
import sys
import threading
import time
from collections.abc import Callable, Mapping
from pathlib import Path
from typing import Any

import evaluator_child
import pytest
from conftest import PRODUCT_UID, by_agent, product_prompts, two_models
from docgen_eval.calls import read_call
from docgen_eval.evaluation import CUT, Executions
from docgen_eval.facts import Facts
from docgen_eval.fake_ollama import FakeAnswer
from docgen_eval.journal import Journal
from docgen_eval.product import Product
from docgen_eval.publishing import EXECUTIONS, FACTS
from docgen_eval.zone import processes_of
from evaluator_child import KEY

pytestmark = pytest.mark.zones


def wait_for(what: Callable[[], object], timeout: float) -> None:
    end = time.monotonic() + timeout
    while not what():
        assert time.monotonic() < end, "it took too long"
        time.sleep(0.05)


def test_a_killed_evaluator_starts_the_execution_again_from_nothing(
    product: Product, tmp_path: Path
) -> None:
    folder = tmp_path / "evaluator"
    killed = threading.Event()

    def answers(request: Mapping[str, Any]) -> FakeAnswer:
        # The first evaluator never gets its answer.
        killed.wait(100)
        return by_agent(request)

    with two_models(answers) as ollama:
        asked = {
            "product": str(product.folder),
            "ollama": ollama.address,
            "uid": PRODUCT_UID,
            "folder": str(folder),
        }
        program = [sys.executable, evaluator_child.__file__, json.dumps(asked)]
        environment = {**os.environ, "PYTHONPATH": str(Path(__file__).parents[1])}
        with subprocess.Popen(program, env=environment) as child:
            try:
                wait_for(lambda: ollama.chats() or child.poll() is not None, 60)
                assert child.poll() is None
                assert processes_of(PRODUCT_UID)
            finally:
                child.send_signal(signal.SIGKILL)
                killed.set()

        # Nothing it started outlives it, though nobody stopped the zone.
        wait_for(lambda: not processes_of(PRODUCT_UID), 10)

        place = evaluator_child.run(product, ollama.address, PRODUCT_UID, folder)

    assert place.recovered == [KEY]
    attempts = place.executions.attempts(KEY)
    assert [attempt.state for attempt in attempts] == ["interrupted", "concluded"], attempts
    first, second = attempts
    assert (first.state, first.causes) == ("interrupted", ["the evaluator stopped before the end"])
    assert (second.state, second.end["code"]) == ("concluded", 0)
    # The new attempt asked exactly what the first had asked: it found nothing of it.
    bodies = place.place(KEY, 1) / "calls" / "bodies"
    chat = max(bodies.glob("*.request.json")).read_bytes()
    assert read_call(chat, product_prompts()).sha256 == second.end["firstRequest"]
    # Only one of them has a result, and the model had the case in both.
    had = Facts(Journal(folder / FACTS)).of_real_models(place.executions)
    assert [(key, attempt.exposure) for key, attempt in had] == [(KEY, second.exposure)] * 2
    assert second.exposure is not None
    assert second.exposure.source == KEY.case
    # And nothing of either is left but the private records.
    assert not list(place.folder.glob("attempts/*/2/place"))


@pytest.mark.usefixtures("product")
def test_the_same_command_goes_on_after_it_was_killed(tmp_path: Path) -> None:
    """In the middle of a task, and nobody removes what it left there."""
    folder = tmp_path / "evaluator"
    options = ("--simulated", "--packaged", "--folder", str(folder))
    command = [sys.executable, "-m", "docgen_eval", *options, "f0", "py-validation"]
    evaluation = Path(__file__).parents[1]
    with subprocess.Popen(command, cwd=evaluation) as evaluator:
        try:
            asked = "attempts/*/1/calls/bodies/*.request.json"
            wait_for(lambda: any(folder.glob(asked)) or evaluator.poll() is not None, 100)
            assert evaluator.poll() is None
        finally:
            evaluator.send_signal(signal.SIGKILL)

    again = subprocess.run(command, cwd=evaluation, capture_output=True, text=True, check=False)
    assert again.returncode == 0, again.stderr
    assert again.stdout.endswith("1 of 1 cases as they should be\n")
    attempts = [attempt for _, attempt in Executions(Journal(folder / EXECUTIONS)).all()]
    cut, *whole = sorted(attempts, key=lambda attempt: attempt.state != "interrupted")
    assert (cut.state, cut.causes) == ("interrupted", [CUT])
    assert [attempt.state for attempt in whole] == ["concluded", "concluded"]
    assert all(attempt.exposure for attempt in attempts)
