"""What an execution took, from what the system and Ollama already say (plan, section 9)."""

import dataclasses
import getpass
import json
import platform
import subprocess
import sys
import time
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from conftest import Starved
from docgen_eval.measures import KIB, Sampler, _role, machine, times
from docgen_eval.relay import CallRecord

MIB = KIB * KIB


def test_the_machine_is_described_without_saying_whose_it_is() -> None:
    facts = machine(["python3"])
    assert facts["cores"] >= 1
    assert facts["programs"]["python3"].startswith("Python 3.")
    assert facts["memoryBytes"] >= facts["availableBytes"] > 0
    assert set(facts["limits"]) == {"memory", "processor"}
    text = json.dumps(facts)
    assert platform.node() not in text
    assert f"/{getpass.getuser()}" not in text


@pytest.mark.parametrize(
    ("program", "cards"),
    [
        (
            "echo 'A card, 8192 MiB'; echo 'Another, 24576 MiB'",
            ["A card, 8192 MiB", "Another, 24576 MiB"],
        ),
        ("echo 'No devices were found'; exit 6", None),
        ("true", None),
    ],
)
def test_the_cards_are_the_ones_that_the_tool_of_the_maker_sees(
    program: str, cards: list[str] | None, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    tool = tmp_path / "nvidia-smi"
    tool.write_text(f"#!/bin/sh\n{program}\n")
    tool.chmod(0o755)
    monkeypatch.setenv("PATH", f"{tmp_path}:/usr/bin:/bin")
    assert machine()["video"] == cards


@pytest.mark.parametrize(
    ("command", "role"),
    [
        (["/app/bin/docgen-cli", "serve", "--port", "0"], "java"),
        (["/app/bin/docgen-cli", "task", "show", "x"], "client"),
        (["/app/lib/engine/docgen-engine"], "engine"),
        (["/usr/bin/python3", "-I", "/evaluator/zone_init.py"], "zone"),
        (["python3", "-m", "unittest"], "command"),
        ([""], "command"),
    ],
)
def test_each_process_has_a_part(command: list[str], role: str) -> None:
    assert _role(command) == role


def test_the_most_memory_of_each_part_is_kept() -> None:
    program = "import sys, time; x = b'x' * (64 << 20); print(1, flush=True); time.sleep(60)"
    child = subprocess.Popen([sys.executable, "-c", program], stdout=subprocess.PIPE)
    try:
        assert child.stdout is not None
        child.stdout.readline()
        ollama = SimpleNamespace(processes=lambda: [child.pid], memory_kills=lambda: 0)
        with Sampler(lambda: [child.pid, 2**22 + 1], ollama) as sampler:
            time.sleep(0.2)
            child.kill()
            child.wait()
            sampler.look()  # the process is not there any more, and the peak stays
    finally:
        child.kill()
        child.communicate()
    peaks = sampler.peaks()
    command, ollama = peaks["command"], peaks["ollama"]
    assert command is not None
    assert ollama is not None
    assert 64 * MIB < command <= ollama < 128 * MIB
    assert peaks["together"] == command + ollama
    assert (peaks["java"], peaks["engine"]) == (0, 0)
    assert Sampler(list).peaks()["ollama"] is None


def test_what_ollama_lost_in_the_meantime_is_counted() -> None:
    ollama = Starved()
    ollama({})  # in an earlier execution
    with Sampler(list, ollama) as sampler:
        assert sampler.ollama_kills == 0
        ollama({})
    assert sampler.ollama_kills == 1
    assert Sampler(list).ollama_kills is None


def test_an_engine_that_had_to_start_again_is_counted() -> None:
    engines: list[subprocess.Popen[bytes]] = []
    sampler = Sampler(lambda: [engine.pid for engine in engines])
    assert sampler.engines == 0
    try:
        for expected in (1, 2):
            # The name is all that tells an engine from the other processes, and it only has one
            # when the program has begun: here, when it says something.
            engine = subprocess.Popen(
                ["/opt/docgen-engine", "-c", "echo; read _"],
                executable="/bin/sh",
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
            )
            engines.append(engine)
            assert engine.stdout is not None
            engine.stdout.readline()
            sampler.look()
            assert sampler.engines == expected
            sampler.look()  # the same one again
            assert sampler.engines == expected
            engine.kill()
            engine.communicate()
    finally:
        for engine in engines:
            engine.kill()
            engine.wait()


def call(agent: str, wall: float, attempt: int = 1, **values: Any) -> CallRecord:
    record = CallRecord(number=1, route="POST /api/chat", started_at="", ended="complete")
    return dataclasses.replace(record, agent=agent, attempt=attempt, wall_ms=wall, **values)


def test_the_parts_of_the_time_add_up() -> None:
    calls = [
        call("planner", 5000, load_ms=1000.0, prompt_ms=1500.0),
        call("planner", 2000, attempt=2),
        call("executor", 3000, prompt_ms=500.0),
        call("debugger", 1000),
        call("executor", 1500),
        call("reviewer", 1000),
    ]
    operations = [{"command": {"durationMillis": 700}}, {"command": None}]
    assert times(calls, operations, 20.0) == {
        "load": 1.0,
        "prompt": 2.0,
        "output": 6.0,
        "attempts": 2.0,
        "corrections": 2.5,
        "commands": 0.7,
        "docgen": 5.8,
        "total": 20.0,
    }
