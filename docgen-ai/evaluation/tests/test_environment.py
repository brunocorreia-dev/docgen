"""The check of the environment (plan, section 10.2): every property, whole and broken."""

import dataclasses
from collections.abc import Callable, Mapping
from pathlib import Path
from typing import Any

import pytest
from conftest import DISK, UID
from docgen_eval import zone as zones
from docgen_eval.environment import defects
from docgen_eval.fake_ollama import FakeModel, FakeOllama, Scripted
from docgen_eval.relay import Relay, RelaySettings
from docgen_eval.zone import (
    HOME,
    TEMPORARY,
    Area,
    Bind,
    Command,
    Forward,
    Machine,
    Zone,
    ZoneSpec,
    processes_of,
)

pytestmark = pytest.mark.zones


@pytest.fixture
def check(area: Area, tmp_path: Path) -> Callable[..., list[str]]:
    def run(spec: ZoneSpec, answers: Mapping[int, str] | None = None) -> list[str]:
        folders = [HOME, TEMPORARY]
        return defects(spec, folders, (TEMPORARY, DISK), tmp_path / "evaluator", answers)

    return run


def test_a_zone_has_every_property(spec: ZoneSpec, check: Callable[..., list[str]]) -> None:
    assert check(spec) == []
    assert processes_of(UID) == []


def test_the_only_way_out_of_the_zone_is_the_relay(
    spec: ZoneSpec, check: Callable[..., list[str]], tmp_path: Path, settings: RelaySettings
) -> None:
    model = FakeModel("only-the-relay-knows:1b")
    ollama, relay = tmp_path / "ollama.sock", tmp_path / "relay" / "relay.sock"
    relay.parent.mkdir()
    with (
        FakeOllama(Scripted({}), [model], ollama),
        Relay(settings, relay, ollama, tmp_path / "record"),
    ):
        connected = dataclasses.replace(
            spec,
            binds=(*spec.binds, Bind(relay.parent, "/relay")),
            forwards=[Forward("tcp:127.0.0.1:11434", "unix:/relay/relay.sock")],
        )
        assert check(connected, {11434: model.name}) == []
        assert check(connected, {11434: "another"}) == ["port 11434 does not lead where it should"]


def test_a_zone_without_the_relay_is_refused(
    spec: ZoneSpec, check: Callable[..., list[str]]
) -> None:
    assert check(spec, {11434: "x"}) == ["port 11434 does not lead where it should"]


def test_a_zone_that_sees_the_evaluator_is_refused(
    spec: ZoneSpec,
    machine: Machine,
    check: Callable[..., list[str]],
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    evaluator = tmp_path / "evaluator"
    evaluator.mkdir()
    # Mounted by mistake, and with files that everyone can read.
    monkeypatch.setattr("docgen_eval.environment.private_folder", lambda folder: folder)
    monkeypatch.setattr("docgen_eval.environment.write_private", Path.write_bytes)
    binds = (*spec.binds, Bind(evaluator, str(evaluator)))
    seen = dataclasses.replace(spec, binds=binds, links=machine.links)

    assert check(seen) == ["the zone reads a file of the evaluator"]


def test_a_variable_that_nobody_listed_is_refused(
    spec: ZoneSpec, check: Callable[..., list[str]], monkeypatch: pytest.MonkeyPatch
) -> None:
    original = Zone.start

    def start(zone: Zone, argv: list[str], **options: Any) -> Command:
        return original(zone, argv, **{**options, "environment": {"TOKEN": "x"}})

    monkeypatch.setattr(Zone, "start", start)

    assert check(spec) == ["unexpected environment variables: TOKEN"]


@pytest.mark.parametrize(
    ("original", "broken", "defect"),
    [
        ("        | os.CLONE_NEWNET\n", "", "the zone has a network"),
        ("        | os.CLONE_NEWNET\n", "", "the zone reaches the machine"),
        ('_call("prctl", PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0)', "pass", "can gain privileges"),
        ("                user=self._uid,\n", "", "the user of the zone has privileges"),
        ("                user=self._uid,\n", "", "is not the expected one"),
        ("(1, 1)", "(0, 0)", "a crash in the zone"),
        (', "hidepid=2")', ")", "processes that are not its own"),
        ("(0 if writable else MS_RDONLY)", "0", "/usr can be changed"),
        ("MS_REMOUNT | MS_RDONLY | MS_NOSUID", "MS_REMOUNT | MS_NOSUID", "/ can be changed"),
        ("flags = MS_NOSUID | MS_NODEV", "flags = MS_NODEV", "change the user"),
    ],
)
def test_a_zone_built_wrong_is_refused(
    original: str,
    broken: str,
    defect: str,
    spec: ZoneSpec,
    check: Callable[..., list[str]],
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    source = zones.INIT.read_text()
    assert source.count(original) == 1, "the first process changed: update this test"
    program = tmp_path / "zone_init.py"
    program.write_text(source.replace(original, broken))
    monkeypatch.setattr(zones, "INIT", program)

    assert any(defect in found for found in check(spec)), check(spec)


def test_a_folder_that_is_not_empty_is_refused(
    spec: ZoneSpec, area: Area, check: Callable[..., list[str]]
) -> None:
    (area.folder / "home" / "left").write_text("from another execution")

    assert check(spec) == [f"{HOME} is not empty"]


@pytest.mark.parametrize("limit", ["memory", "processes", "disk", "time"])
def test_a_limit_that_does_not_work_is_refused(
    limit: str,
    spec: ZoneSpec,
    check: Callable[..., list[str]],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    if limit == "time":
        monkeypatch.setattr(zones.Command, "kill", lambda command: None)
        monkeypatch.setattr(zones, "STOP_TIMEOUT", 0.5)
        assert any("did not end" in found for found in check(spec))
        return
    # The zone gets more than it declares.
    real = Zone.__enter__

    def enter(zone: Zone) -> Zone:
        if limit != "disk":
            declared = zone.spec
            larger = dataclasses.replace(
                declared.limits, **{limit: getattr(declared.limits, limit) * 3}
            )
            zone.spec = dataclasses.replace(declared, limits=larger)
        return real(zone)

    monkeypatch.setattr(Zone, "__enter__", enter)
    if limit == "memory":
        # Over the declared limit nothing happens; the program ends by itself.
        monkeypatch.setattr(
            "docgen_eval.environment._MEMORY", f"x = b'x' * {spec.limits.memory * 2}"
        )
    if limit == "disk":
        found = defects(spec, [], (TEMPORARY, DISK // 2), zones.INIT.parent, None)
        assert found == ["the limit of disk is not respected"]
        return
    assert check(spec) == [f"the limit of {limit} is not respected"]
