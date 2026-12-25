"""The commands of the evaluator: what each one refuses, and what it writes down."""

import json
import os
from collections.abc import Callable
from pathlib import Path
from typing import Any

import pytest
from docgen_eval import __main__ as commands
from docgen_eval.evaluation import EvaluationError, Executions, Key, Outcome, Workplace
from docgen_eval.journal import Journal
from docgen_eval.provider import OUT_OF_MEMORY, NotLoadedError
from docgen_eval.publishing import EXECUTIONS, FACTS
from docgen_eval.validation import Validation

type Run = Callable[..., tuple[int, str, str]]

KEYS = [Key("e1", "baseline", "a model", case, 1) for case in ("one", "two")]
CUT = Outcome("interrupted", ("provider: cut",))


@pytest.fixture
def folder(tmp_path: Path) -> Path:
    return tmp_path / "eval"


@pytest.fixture
def run(folder: Path, monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]) -> Run:
    """The command line, without the zones. Returns its status and what it said."""
    monkeypatch.setattr(commands.os, "geteuid", lambda: 0)
    monkeypatch.setattr(commands, "own_mounts", lambda: None)

    def run(*arguments: str) -> tuple[int, str, str]:
        status = commands.main(["--folder", str(folder), *arguments])
        said = capsys.readouterr()
        return status, said.out, said.err

    return run


def recorded(folder: Path) -> list[Any]:
    return list(Journal(folder / EXECUTIONS))


def stopped(folder: Path) -> None:
    """An evaluation with one result, and then the same interruption three times in a row."""
    place = Workplace(folder)
    outcomes = iter((Outcome("concluded", (), {"success": True}), CUT, CUT, CUT))
    with pytest.raises(EvaluationError):
        list(place.run(KEYS, lambda *_: next(outcomes)))
    place.close()


def test_every_command_says_what_it_is_for(capsys: pytest.CaptureFixture[str]) -> None:
    with pytest.raises(SystemExit) as ended:
        commands.parser().parse_args(["--help"])
    said = capsys.readouterr().out
    assert ended.value.code == 0
    for name in ("check", "validate", "draw", "record", "f0", "run", "judge", "resume", "void"):
        assert getattr(commands.Commands, name).__doc__
        assert name in said


def test_only_root_can_make_the_zones(run: Run, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(commands.os, "geteuid", lambda: 1000)
    assert run("--simulated", "check") == (2, "", "error: only root can make the zones\n")


def test_the_umask_of_the_machine_does_not_reach_the_zones(run: Run) -> None:
    earlier = os.umask(0o077)
    try:
        run("report")
        assert os.umask(0o077) == 0o022
    finally:
        os.umask(earlier)


@pytest.mark.parametrize(
    ("arguments", "reason"),
    [
        (["f0"], "F0 is only for the simulated provider"),
        (["--simulated", "f0", "java-bug", "java-bag"], "not in the evaluator: java-bag"),
        (["check"], "say which provider: --simulated, or --ollama and --models"),
        (["run", "F1"], "say which provider"),
        (["--simulated", "publish"], "there is no such evaluation in this folder"),
        (["draw"], "the list is closed: --again makes another draw"),
        (["validate", "java-bug", "java-bag"], "not in the evaluator: java-bag"),
        (["record", "planner-nobody"], "not in the evaluator: planner-nobody"),
        (["judge", "nothing", "--reason", "x"], "not in the evaluator: nothing"),
        (["report"], "there is no such evaluation in this folder"),
        (["resume", "--correction", "x"], "there is no such evaluation in this folder"),
    ],
)
def test_what_makes_no_sense_is_refused_at_once(
    run: Run, folder: Path, arguments: list[str], reason: str
) -> None:
    status, said, error = run(*arguments)
    assert (status, said) == (1, "")
    assert error.startswith(f"error: {reason}")
    assert not (folder / EXECUTIONS).exists()


def test_a_model_that_does_not_load_any_more_is_said(
    run: Run, monkeypatch: pytest.MonkeyPatch
) -> None:
    def get_to_know_it(_: commands.Commands) -> int:
        raise NotLoadedError(OUT_OF_MEMORY)

    monkeypatch.setattr(commands.Commands, "run", get_to_know_it)
    assert run("--simulated", "run", "F2") == (1, "", f"error: {OUT_OF_MEMORY}\n")


def test_the_folder_is_never_a_personal_one(capsys: pytest.CaptureFixture[str], run: Run) -> None:
    assert commands.main(["--folder", str(Path.home() / "eval"), "report"]) == 1
    assert "cannot be inside a personal one" in capsys.readouterr().err
    assert not (Path.home() / "eval").exists()


def test_simulated_results_have_a_folder_of_their_own() -> None:
    folders = {
        commands.folder_of(commands.parser().parse_args([*arguments, "report"]))
        for arguments in ([], ["--simulated"])
    }
    assert len(folders) == 2


def test_an_evaluation_goes_on_after_somebody_says_what_was_corrected(
    run: Run, folder: Path
) -> None:
    stopped(folder)
    lines = recorded(folder)
    status, _, error = run("resume", "--correction", " ")
    assert (status, recorded(folder)) == (1, lines), error
    assert run("resume", "--correction", "Ollama had no disk left")[0] == 0
    assert recorded(folder)[-1]["correction"] == "Ollama had no disk left"
    place = Workplace(folder)
    another = Key("e1", "baseline", "a model", "three", 1)
    done = [key for key, _ in place.run([*KEYS, another], lambda *_: Outcome("concluded"))]
    place.close()
    assert done == [another]  # the one that spent its attempts does not get new ones


def test_what_a_defect_reached_is_taken_back(run: Run, folder: Path) -> None:
    stopped(folder)
    lines = recorded(folder)
    status, _, error = run("void", "--cause", "a defect", "baseline/a model/nothing/1")
    assert (status, recorded(folder)) == (1, lines)
    assert "not in the record: baseline/a model/nothing/1" in error

    assert run("void", "--cause", "a defect of the judge", str(KEYS[0]))[0] == 0
    [line] = recorded(folder)[len(lines) :]
    assert (line["event"], line["causes"]) == ("void", ["a defect of the judge"])
    assert Executions(Journal(folder / EXECUTIONS)).concluded() == {}


def test_a_phase_gets_more_hours_with_a_reason(run: Run, folder: Path) -> None:
    stopped(folder)
    asked = ("extend", "F1", "--hours", "2", "--reason")
    assert run(*asked, " ")[0] == 1
    assert run(*asked, "the machine is slower")[0] == 0
    assert Executions(Journal(folder / EXECUTIONS)).more("e1", "F1") == 2


def test_the_list_is_closed_once(run: Run, tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    results, frozen = tmp_path / "results", tmp_path / "frozen.json"
    monkeypatch.setattr(commands, "RESULTS", results)
    monkeypatch.setattr(commands, "FROZEN", frozen)
    assert run("draw", "--seed", "a seed")[0] == 0
    first = json.loads(frozen.read_text(encoding="utf-8"))
    assert first["seed"] == "a seed"
    assert run("draw", "--seed", "another")[0] == 1
    assert json.loads(frozen.read_text(encoding="utf-8")) == first
    assert run("draw", "--again")[0] == 0
    assert json.loads(frozen.read_text(encoding="utf-8")) != first

    results.mkdir()
    status, _, error = run("draw", "--again")
    assert (status, error) == (
        1,
        "error: there are results already: the list does not change any more\n",
    )


def test_a_correction_that_is_not_valid_judges_nothing(
    run: Run, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    frozen = tmp_path / "frozen.json"
    frozen.write_bytes(commands.FROZEN.read_bytes())
    before = frozen.read_bytes()
    monkeypatch.setattr(commands, "FROZEN", frozen)
    problem = "the checks accept the wrong solution"
    monkeypatch.setattr(commands, "validate", lambda case, *_: Validation(case.id, "", (problem,)))
    status, said, error = run("judge", "java-bug", "--reason", "a check was not right")
    assert (status, error) == (1, "error: a case that is not valid measures nothing\n")
    assert f"java-bug: {problem}" in said
    assert frozen.read_bytes() == before


def test_only_an_f0_that_passed_is_published(
    run: Run, folder: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    published = tmp_path / "f0"
    monkeypatch.setattr(commands.f0, "RECORD", published)
    stopped(folder)
    status, _, error = run("--simulated", "publish")
    assert (status, error) == (
        1,
        "error: only an F0 with every case as it should be is published\n",
    )
    assert not published.exists()
    monkeypatch.setattr(commands.f0, "passed", lambda *_: True)
    assert run("--simulated", "publish")[0] == 0
    assert {path.name for path in published.iterdir()} == {EXECUTIONS, FACTS}
    assert recorded(published) == recorded(folder)


def test_what_was_published_can_be_shown_again(
    run: Run, folder: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    class Page:
        def __init__(self, executions: Executions, *_: Any) -> None:
            self._results = len(executions.concluded())

        def page(self) -> str:
            return f"{self._results} results\n"

    monkeypatch.setattr(commands, "Report", Page)
    monkeypatch.setattr(commands, "RESULTS", tmp_path / "results")
    monkeypatch.setattr(commands.f0, "RECORD", tmp_path / "f0")
    stopped(tmp_path / "f0")
    assert run("--simulated", "report", "--published")[:2] == (0, "1 results\n")
    assert run("--simulated", "report")[0] == run("report", "--published")[0] == 1


def test_what_is_private_goes_out_of_the_folder_only_in_a_file(run: Run, folder: Path) -> None:
    stopped(folder)
    file = folder.parent / "private.tar.gz"
    assert run("pack", str(file))[0] == 0
    assert file.stat().st_size > 100
    status, _, error = run("pack", str(commands.CHECKOUT / "private.tar.gz"))
    assert (status, "not for the repository" in error) == (1, True)
