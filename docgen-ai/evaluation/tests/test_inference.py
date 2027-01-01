"""Ollama in a zone without a network, with the simulated one in its place (plan, 10.1)."""

import dataclasses
import os
import signal
import socket
import stat
from collections.abc import Iterator
from pathlib import Path

import pytest
from conftest import MIB, UID
from docgen_eval.inference import SOCKET, Inference, Room, Server, installed
from docgen_eval.provider import ENVIRONMENT, ProviderError
from docgen_eval.simulated import MODELS, server
from docgen_eval.zone import HOME, PROGRAMS, Bind, Machine, ZoneError

pytestmark = pytest.mark.zones

ROOM = Room(uid=UID + 200_000)


@pytest.fixture(scope="module")
def simulated(tmp_path_factory: pytest.TempPathFactory) -> Server:
    return server(tmp_path_factory.mktemp("simulated"))


@pytest.fixture
def inference(simulated: Server, machine: Machine, tmp_path: Path) -> Iterator[Inference]:
    with Inference(simulated, machine, tmp_path / "inference", ROOM) as inference:
        yield inference


def test_the_zone_of_the_provider_has_every_property(
    simulated: Server, machine: Machine, tmp_path: Path
) -> None:
    inference = Inference(simulated, machine, tmp_path / "inference", ROOM)
    assert inference.check(tmp_path / "check") == []
    # Nothing was started, and what was tried is not there any more.
    assert (inference.starts, inference.processes()) == (0, [])


def test_the_models_answer_from_inside_the_zone(inference: Inference) -> None:
    provider = inference.provider
    assert provider.simulated
    assert {m["name"] for m in provider.ask("GET /api/tags")[1]["models"]} == {
        model.name for model in MODELS
    }
    assert provider.renew(MODELS[0].name, 8192).window == 8192
    assert len(inference.processes()) > 1
    # Only root may enter where the socket is: the zones of the product and of the judge may not.
    folder = Path(provider.address).parent  # type: ignore[arg-type]
    assert (folder.stat().st_uid, stat.S_IMODE(folder.stat().st_mode)) == (0, 0o700)


def test_it_starts_again_if_it_ended(inference: Inference) -> None:
    inference.ready()
    assert inference.starts == 1
    program = f"{PROGRAMS}/python3".encode()
    [ollama] = [
        process
        for process in inference.processes()
        if Path(f"/proc/{process}/cmdline").read_bytes().startswith(program)
        and b"docgen_eval.simulated" in Path(f"/proc/{process}/cmdline").read_bytes()
    ]
    os.kill(ollama, signal.SIGKILL)
    # At once, before anybody could have said that it ended.
    inference.ready()
    assert inference.starts == 2
    assert inference.provider.version()


def test_it_starts_where_the_one_of_a_killed_evaluator_was(
    simulated: Server, machine: Machine, tmp_path: Path
) -> None:
    """Nobody removed its socket, nor the folder of its area (plan, 6.4)."""
    folder = tmp_path / "inference"
    for left in ("serve", "area"):
        (folder / left).mkdir(parents=True)
    with socket.socket(socket.AF_UNIX) as listener:
        listener.bind(str(folder / "serve" / SOCKET))
    with Inference(simulated, machine, folder, ROOM) as inference:
        assert inference.provider.version()


def test_what_the_system_ends_there_for_lack_of_memory_is_counted(
    simulated: Server, machine: Machine, tmp_path: Path
) -> None:
    limits = dataclasses.replace(ROOM.limits, memory=192 * MIB)
    room = dataclasses.replace(ROOM, limits=limits, disk=32 * MIB)
    with Inference(simulated, machine, tmp_path / "inference", room) as inference:
        assert inference.memory_kills() == 0
        assert inference._zone is not None
        big = ("python3", "-c", "len(bytearray(1024**3))")
        assert inference._zone.run(big, timeout=30).code == -signal.SIGKILL
        assert inference.memory_kills() == 1
        assert inference.provider.version()  # Ollama itself is still there


def test_what_it_logged_is_kept_for_a_person(machine: Machine, tmp_path: Path) -> None:
    broken = Server(argv=("/bin/sh", "-c", "echo no such model; exit 1"), binds=())
    for _ in range(2):  # as two sessions in the same folder
        with (
            pytest.raises(ProviderError),
            Inference(broken, machine, tmp_path / "inference", ROOM),
        ):
            pass
    logs = sorted((tmp_path / "inference").glob("ollama-*.txt"))
    assert [log.read_text() for log in logs] == ["no such model\n"] * 2
    assert {stat.S_IMODE(log.stat().st_mode) for log in logs} == {0o600}
    assert not (tmp_path / "inference" / "serve").exists()


def test_it_sees_no_personal_folder(machine: Machine, tmp_path: Path) -> None:
    personal = Server(argv=("/bin/true",), binds=(Bind(Path.home(), "/models"),))
    with (
        pytest.raises(ZoneError, match="personal folder"),
        Inference(personal, machine, tmp_path / "inference", ROOM),
    ):
        pass


def test_the_real_one_only_reads_its_models() -> None:
    real = installed(Path("/opt/ollama"), Path("/srv/models"))
    assert not real.simulated
    assert not any(bind.writable for bind in real.binds)
    assert {**ENVIRONMENT, "OLLAMA_MODELS": "/models"}.items() <= real.environment.items()
    assert not real.environment["OLLAMA_MODELS"].startswith(HOME)
