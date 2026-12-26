"""The zones, with real namespaces. They need Linux and root: see evaluation/README.md."""

import dataclasses
import json
import os
import signal
import subprocess
import sys
import time
from collections.abc import Callable
from pathlib import Path

import pytest
from conftest import MIB, UID
from docgen_eval import cgroups
from docgen_eval import zone as zones
from docgen_eval.cgroups import PARENT, ROOT, ControlGroup, Limits, remove_leftovers
from docgen_eval.zone import (
    HOME,
    PROGRAMS,
    TEMPORARY,
    Area,
    Bind,
    Zone,
    ZoneError,
    ZoneSpec,
    processes_of,
)

pytestmark = pytest.mark.zones

PYTHON = f"{PROGRAMS}/python3"


def python(zone: Zone, code: str, timeout: float = 20) -> str:
    result = zone.run([PYTHON, "-I", "-c", code], timeout=timeout)
    assert result.code == 0, result.errors.decode()
    return result.output.decode().strip()


# ---------- running programs ----------


def test_programs_run_with_what_they_are_given(spec: ZoneSpec) -> None:
    with Zone(spec) as zone:
        result = zone.run(
            ["/bin/sh", "-c", 'cat; echo "$HOME $EXTRA $(pwd)"; echo problem >&2; exit 7'],
            timeout=10,
            cwd=HOME,
            environment={"EXTRA": "olá"},
            stdin=b"entrada\n",
        )

    assert result.code == 7
    assert result.output.decode() == f"entrada\n{HOME} olá {HOME}\n"
    assert result.errors == b"problem\n"


def test_the_programs_of_the_cases_work_in_a_zone(spec: ZoneSpec) -> None:
    larger = dataclasses.replace(spec, limits=Limits(memory=1024 * MIB, processes=200, cpus=2))
    with Zone(larger) as zone:
        for argv in (["java", "-version"], ["node", "--version"], ["python3", "--version"]):
            assert zone.run([f"{PROGRAMS}/{argv[0]}", argv[1]], timeout=30).code == 0


def test_programs_run_at_the_same_time(spec: ZoneSpec) -> None:
    with Zone(spec) as zone:
        slow = zone.start(["/bin/sleep", "0.5"])
        assert zone.run(["/bin/true"], timeout=5).seconds < 0.4
        assert slow.running()
        assert slow.wait(5).code == 0


def test_a_long_output_is_cut_and_does_not_block_the_program(spec: ZoneSpec) -> None:
    with Zone(spec) as zone:
        result = zone.run(["/usr/bin/head", "-c", "20000000", "/dev/zero"], timeout=20, keep=1000)

    assert result.code == 0
    assert len(result.output) == 1000


def test_a_process_left_behind_does_not_hold_the_answer(spec: ZoneSpec) -> None:
    with Zone(spec) as zone:
        result = zone.run(["/bin/sh", "-c", "sleep 30 & echo done"], timeout=10)

    assert result.output == b"done\n"
    assert result.seconds < 5


def test_the_time_limit_ends_the_program_and_its_children(spec: ZoneSpec) -> None:
    with Zone(spec) as zone:
        result = zone.run(["/bin/sh", "-c", "sleep 30 & sleep 30"], timeout=0.3)
        time.sleep(0.1)
        assert len(zone.processes()) == 2  # only the ones that keep the zone

    assert result.code is None


def test_a_program_that_does_not_exist_is_a_mistake_of_the_evaluator(spec: ZoneSpec) -> None:
    with Zone(spec) as zone, pytest.raises(ZoneError, match="No such file"):
        zone.run(["/bin/nothing-here"], timeout=5)


def test_memory_over_the_limit_ends_the_program_and_not_the_zone(spec: ZoneSpec) -> None:
    # Many small processes: Linux would otherwise choose the largest, which can be the zone's own.
    hogs = """
import os, time
for _ in range(20):
    if os.fork() == 0:
        kept = b'x' * (12 << 20)
        time.sleep(3)
        os._exit(0)
for _ in range(20): os.wait()
"""
    with Zone(spec) as zone:
        zone.run([PYTHON, "-I", "-c", hogs], timeout=20)
        assert python(zone, "print('still here')") == "still here"

    assert zone.usage.memory_kills > 0
    assert zone.usage.peak_memory <= spec.limits.memory


def test_a_zone_starts_whichever_of_its_processes_is_faster(
    spec: ZoneSpec, change_init: Callable[[str, str], None]
) -> None:
    """On a busy machine, the one that waits outside may only go on when the zone is ready."""
    fork = "    if child:\n"
    change_init(fork, f"{fork}        __import__('time').sleep(0.5)\n")
    with Zone(spec) as zone:
        assert zone.run(["/bin/true"], timeout=10).code == 0


def test_many_programs_that_end_at_once_do_not_freeze_the_zone(
    spec: ZoneSpec, capfd: pytest.CaptureFixture[str]
) -> None:
    """Linux tells the first process of the zone about each one, faster than it can listen."""
    with Zone(spec) as zone:
        keepers = zone.processes()
        for _ in range(20):
            end = time.monotonic() + 0.05
            while time.monotonic() < end:
                for pid in keepers:
                    os.kill(pid, signal.SIGCHLD)
            assert zone.run(["/bin/true"], timeout=5).code == 0
    # Python can freeze while it reports a signal that it had no room to note, but not every time.
    assert capfd.readouterr().err == ""


def test_what_is_written_stays_after_the_zone(spec: ZoneSpec, area: Area) -> None:
    with Zone(spec) as zone:
        python(zone, f"open('{TEMPORARY}/answer', 'w').write('42')")

    assert (area.folder / "temporary" / "answer").read_text() == "42"


def test_a_personal_folder_is_never_mounted(spec: ZoneSpec) -> None:
    personal = Bind(Path.home(), "/personal")
    with pytest.raises(ZoneError, match="personal folder"):
        Zone(dataclasses.replace(spec, binds=(*spec.binds, personal)))


def test_a_zone_never_runs_as_a_user_of_the_machine(spec: ZoneSpec) -> None:
    with pytest.raises(ZoneError, match="does not have"):
        Zone(dataclasses.replace(spec, uid=0))


def test_a_zone_that_does_not_start_leaves_nothing(spec: ZoneSpec) -> None:
    missing = Bind(Path("/usr/nothing-here"), "/nothing")
    with pytest.raises(ZoneError, match="did not start"):
        Zone(dataclasses.replace(spec, binds=(*spec.binds, missing))).__enter__()

    assert processes_of(UID) == []
    assert not list(ROOT.glob(f"**/{PARENT}/{spec.name}"))


# ---------- the end of a zone ----------

STAYS = """
import os, signal, time
if os.fork() == 0:
    os.setsid()
    if os.fork() == 0:
        signal.signal(signal.SIGTERM, signal.SIG_IGN)
        os.closerange(0, 3)
        time.sleep(600)
    os._exit(0)
os.wait()
"""


def test_nothing_of_the_zone_is_alive_after_it(spec: ZoneSpec) -> None:
    with Zone(spec) as zone:
        python(zone, STAYS)
        assert len(processes_of(UID)) == 1

    assert processes_of(UID) == []


EVALUATOR = """
import json, sys, time
from pathlib import Path
sys.path.insert(0, sys.argv[1])
from docgen_eval.cgroups import Limits
from docgen_eval.zone import Area, Bind, Machine, WORK, Zone, ZoneSpec, own_mounts
own_mounts()
area = Area(Path(sys.argv[2]) / "area", 1 << 20)
machine = Machine.with_programs([])
binds = (*machine.binds, Bind(area.folder, WORK, writable=True))
spec = ZoneSpec(sys.argv[3], int(sys.argv[4]), Limits(1 << 28, 20, 1), {}, binds, machine.links)
with Zone(spec) as zone:
    zone.start(["/bin/sleep", "600"])
    zone.run(["/bin/true"], timeout=5)
    print("ready", flush=True)
    time.sleep(600)
"""


def test_the_zone_ends_when_the_evaluator_is_killed(tmp_path: Path) -> None:
    name = f"killed-{os.getpid()}"
    source = str(Path(zones.__file__).parents[1])
    evaluator = subprocess.Popen(
        [sys.executable, "-c", EVALUATOR, source, str(tmp_path), name, str(UID)],
        stdout=subprocess.PIPE,
    )
    assert evaluator.stdout is not None
    assert evaluator.stdout.readline() == b"ready\n"
    assert len(processes_of(UID)) == 1

    evaluator.send_signal(signal.SIGKILL)
    evaluator.wait()
    evaluator.stdout.close()

    groups = list(ROOT.glob(f"**/{PARENT}/{name}"))
    assert groups
    limit = time.monotonic() + 10
    while processes_of(UID) or any((group / "cgroup.procs").read_text() for group in groups):
        assert time.monotonic() < limit
        time.sleep(0.02)
    assert str(tmp_path) not in Path("/proc/self/mountinfo").read_text()

    remove_leftovers()
    assert not [group for group in groups if group.exists()]


def test_a_zone_waits_for_the_end_of_the_one_before_it(spec: ZoneSpec) -> None:
    # Linux takes a moment to end the zone of an evaluator that was killed, and the zone of the
    # next evaluator has the same name.
    before = ControlGroup(spec.name, spec.limits)
    with subprocess.Popen(["/bin/sleep", "0.5"]) as ending:
        before.add(ending.pid)
        before._close()  # as Linux does when the evaluator is killed
        remove_leftovers()
        with Zone(spec) as zone:
            assert zone.run(["/bin/true"], timeout=10).code == 0


def test_a_new_group_is_not_a_leftover(spec: ZoneSpec) -> None:
    # It is empty until its first process, and another evaluator may start in the meantime.
    group = ControlGroup(spec.name, spec.limits)
    remove_leftovers()
    with subprocess.Popen(["/bin/sleep", "600"]) as program:
        group.add(program.pid)
        assert group.processes() == [program.pid]
        group.remove()
    assert not list(ROOT.glob(f"**/{PARENT}/{spec.name}"))


def test_a_zone_does_not_take_the_place_of_one_in_use(
    spec: ZoneSpec, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(cgroups, "ENDING", 0.2)
    used = ControlGroup(spec.name, spec.limits)
    with subprocess.Popen(["/bin/sleep", "600"]) as program:
        used.add(program.pid)
        try:
            with pytest.raises(FileExistsError):
                Zone(spec).__enter__()
            assert program.poll() is None
            assert used.processes() == [program.pid]
        finally:
            program.kill()
            used.remove()


def test_the_report_of_a_zone_can_be_published(spec: ZoneSpec) -> None:
    with Zone(spec) as zone:
        python(zone, "print(1)")

    assert json.dumps(dataclasses.asdict(zone.usage))
    assert zone.usage.peak_memory > 0
