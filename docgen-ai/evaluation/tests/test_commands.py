"""The commands of the evaluator: what each one refuses, and what it writes down."""

import contextlib
import dataclasses
import json
import os
import shutil
import time
from collections.abc import Callable, Iterator
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from docgen_eval import __main__ as commands
from docgen_eval import phases
from docgen_eval.case import CASES, load_all
from docgen_eval.evaluation import EvaluationError, Executions, Key, Outcome, Workplace
from docgen_eval.facts import Facts
from docgen_eval.frozen import Frozen
from docgen_eval.journal import Journal
from docgen_eval.provider import OUT_OF_MEMORY, NotLoadedError
from docgen_eval.publishing import EXECUTIONS, FACTS
from docgen_eval.steps import AGENTS, StepCase, load_steps
from docgen_eval.validation import Validation
from test_configurations import about, whole
from test_reference import lost
from test_report import task

type Run = Callable[..., tuple[int, str, str]]

KEYS = [Key("e1", "baseline", "a model", case, 1) for case in ("one", "two")]
CUT = Outcome("interrupted", ("provider: cut",))
ENDED = {"failure": None, "ended": "finished"}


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


def sessions(
    folder: Path,
    execute: Callable[[Key, Path], Outcome],
    name: Callable[[str, bool], str] = lambda model, controlled: f"{model}@{controlled}",
) -> Callable[[commands.Commands], Any]:
    """The phases are the real ones, and what an execution gives is what the test says."""

    @contextlib.contextmanager
    def session(_: commands.Commands) -> Iterator[Any]:
        with contextlib.closing(Workplace(folder)) as place:
            yield SimpleNamespace(
                phases=lambda candidates: phases.Phases(
                    *("e1", place.executions, Frozen.load(), (), candidates), name
                ),
                run=lambda keys: place.run(keys, execute),
            )

    return session


def test_a_phase_out_of_time_says_what_to_do_and_waits(
    run: Run, folder: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The whole way of a person: the phase stops, somebody looks and gives time, it goes on."""
    monkeypatch.setattr(phases, "HOURS", {**phases.HOURS, "F1": 1e-9})
    began: list[Key] = []

    def execute(key: Key, _: Path) -> Outcome:
        began.append(key)
        time.sleep(0.005)
        return CUT if len(began) == 1 else Outcome("concluded", (), {"success": True, **ENDED})

    monkeypatch.setattr(commands.Commands, "_session", sessions(folder, execute))
    for _ in range(2):
        status, said, error = run("--simulated", "run", "F1")
        assert (status, len(began)) == (1, 1)
        assert error.startswith("error: F1 took more than the time it has: 0.00 hours, of 0.00.")
        assert "extend F1 --hours H --reason R" in error
        assert "ended" not in said
    assert run("extend", "F1", "--hours", "1", "--reason", "the machine was busy")[0] == 0
    status, said, error = run("--simulated", "run", "F1")
    assert (status, error) == (0, "")
    assert "F1 ended, with 0 executions without a result" in said
    # The one that was interrupted ran again, and only after there was time for it.
    assert began == [began[0], *Executions(Journal(folder / EXECUTIONS)).concluded()]


def test_the_page_says_why_no_model_goes_on(
    run: Run, folder: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The whole way of a person whose computer has no room for any small model."""
    began: list[Key] = []

    def execute(key: Key, _: Path) -> Outcome:
        began.append(key)
        model = key.configuration.partition("@")[0]
        end = lost() if model in commands.SIMULATED.small else task(True, 60)
        said = Facts(Journal(folder / FACTS)).add(about(model))
        return Outcome("concluded", (), {**end, "facts": said, "firstRequest": "same"})

    monkeypatch.setattr(
        *(commands.Commands, "_session"),
        sessions(folder, execute, lambda model, line: whole(about(model, controlled=line))),
    )
    assert run("--simulated", "run", "F1")[0] == 0
    status, page, error = run("--simulated", "report")
    assert (status, error) == (0, "")
    assert "| F1 | 10 de 10 | 0 |" in page
    assert "Modelo de referência: **nenhum**." in page
    assert page.count("| não termina neste hardware: falta memória (") == 3

    status, said, error = run("--simulated", "run", "F2")
    assert (status, error) == (0, "")
    assert "F2 has nothing to run: no small model finishes a task in this hardware" in said
    for phase in ("F3", "F4"):
        assert run("--simulated", "run", phase) == (
            *(1, ""),
            "error: no small model finishes a task in this hardware\n",
        )
    assert len(began) == 10
    assert run("--simulated", "report") == (0, page, "")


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


@pytest.mark.parametrize("hours", ["0", "-1", "inf", "nan"])
def test_more_time_is_a_number_of_hours(run: Run, folder: Path, hours: str) -> None:
    stopped(folder)
    lines = recorded(folder)
    status, _, error = run("extend", "F1", f"--hours={hours}", "--reason", "it is slower")
    assert (status, recorded(folder)) == (1, lines)
    assert error == "error: more time for a phase needs its hours and a reason\n"


@pytest.fixture
def frozen(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> Path:
    """The list of the repository, where the commands may change it."""
    frozen = tmp_path / "frozen.json"
    frozen.write_bytes(commands.FROZEN.read_bytes())
    monkeypatch.setattr(commands, "FROZEN", frozen)
    monkeypatch.setattr(commands, "RESULTS", tmp_path / "results")
    return frozen


def made_again(monkeypatch: pytest.MonkeyPatch) -> dict[str, StepCase]:
    """The same steps, as if somebody had made them of a repository that nobody draws."""
    steps = load_steps(load_all())
    material = steps["documenter-py-timeout"].case
    steps = {name: dataclasses.replace(step, case=material) for name, step in steps.items()}
    monkeypatch.setattr(commands, "load_steps", lambda *_: steps)
    return steps


def test_the_list_is_closed_once(
    run: Run, frozen: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    results = tmp_path / "results"
    frozen.unlink()
    made_again(monkeypatch)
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


@pytest.mark.parametrize("first", [True, False])
def test_a_draw_that_keeps_the_case_of_a_step_changes_nothing(
    run: Run, frozen: Path, first: bool
) -> None:
    """The seed is the one of the independent review. It keeps two cases that have six steps."""
    before = frozen.read_bytes()
    if first:
        frozen.unlink()
    status, said, error = run("draw", "--again", "--seed", "review-1")
    assert (status, said) == (1, "")
    assert error.startswith("error: 6 steps show a reserved case before the last phase: ")
    assert "with the same seed" in error
    assert not frozen.exists() if first else frozen.read_bytes() == before
    assert {path.name for path in frozen.parent.iterdir()} - {"frozen.json"} == {"eval"}


def test_the_way_out_is_to_make_the_steps_again(
    run: Run, frozen: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """And never another seed: the draw would depend on the steps that there are."""
    made_again(monkeypatch)
    assert run("draw", "--again", "--seed", "review-1")[0] == 0
    closed = json.loads(frozen.read_text(encoding="utf-8"))
    assert (closed["seed"], len(closed["steps"])) == ("review-1", 42)


@pytest.mark.parametrize("agent", AGENTS)
def test_the_list_is_only_closed_with_the_steps_of_the_plan(
    run: Run, frozen: Path, monkeypatch: pytest.MonkeyPatch, agent: str
) -> None:
    before, steps = frozen.read_bytes(), made_again(monkeypatch)
    del steps[next(name for name, step in steps.items() if step.agent == agent)]
    status, _, error = run("draw", "--again")
    assert (status, frozen.read_bytes()) == (1, before)
    assert error == f"error: {agent}: {AGENTS[agent] - 1} steps, and the plan has {AGENTS[agent]}\n"


def test_a_step_that_nobody_recorded_closes_no_list(
    run: Run, frozen: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    before = frozen.read_bytes()
    copy = shutil.copytree(CASES / "steps", tmp_path / "steps")
    (copy / "planner-java-bug" / "request.json").unlink()
    monkeypatch.setattr(commands, "load_steps", lambda cases: load_steps(cases, copy))
    status, _, error = run("draw", "--again")
    assert (status, frozen.read_bytes()) == (1, before)
    assert error == "error: step planner-java-bug: there is no request.json: record it\n"


@pytest.mark.parametrize("simulated", [True, False])
def test_nobody_draws_after_a_real_model_ran(
    run: Run, folder: Path, frozen: Path, simulated: bool
) -> None:
    """Published or not, somebody may have seen what it did with a case."""
    before = frozen.read_bytes()
    with contextlib.closing(Workplace(folder)) as place:
        facts = Facts(Journal(folder / FACTS)).add({"provider": {"simulated": simulated}})
        end = Outcome("concluded", (), {"success": True, "facts": facts})
        list(place.run(KEYS, lambda *_: end))
    status, _, error = run("draw", "--again")
    assert status == (0 if simulated else 1), error
    if not simulated:
        assert error.startswith("error: there are results already")
    # The same cases and no seed give the same list.
    assert frozen.read_bytes() == before


@pytest.mark.parametrize(("facts", "status"), [({}, 0), ({"facts": "a name that is lost"}, 1)])
def test_who_lost_its_facts_is_taken_for_a_real_model(
    run: Run, folder: Path, frozen: Path, facts: dict[str, str], status: int
) -> None:
    """Nobody knows any more which model had the case. What was cut before it had facts showed
    nothing."""
    before, causes = frozen.read_bytes(), iter(("one", "two", "three"))
    with contextlib.closing(Workplace(folder)) as place:
        list(place.run(KEYS[:1], lambda *_: Outcome("interrupted", (next(causes),), facts)))
    assert run("draw", "--again")[0] == status
    assert frozen.read_bytes() == before


def test_no_correction_goes_to_a_list_that_shows_a_reserved_case(
    run: Run, frozen: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    cases, steps = load_all(), load_steps(load_all())
    another = dataclasses.replace(cases["java-bug"], sha256="0" * 64)
    kept = cases[Frozen.load(frozen).reserved[0]]
    shown = dataclasses.replace(steps["planner-java-bug"], case=kept)
    monkeypatch.setattr(commands, "load_all", lambda: {**cases, "java-bug": another})
    monkeypatch.setattr(commands, "load_steps", lambda *_: {**steps, "planner-java-bug": shown})
    monkeypatch.setattr(commands, "validate", lambda case, *_: Validation(case.id, "", ()))
    before = frozen.read_bytes()
    status, _, error = run("--simulated", "judge", "java-bug", "--reason", "a check was not right")
    assert (status, frozen.read_bytes()) == (1, before)
    assert error == (
        "error: 1 step shows a reserved case before the last phase: planner-java-bug\n"
    )


def test_a_correction_that_is_not_valid_judges_nothing(
    run: Run, frozen: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    before = frozen.read_bytes()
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


def test_the_beginning_of_the_name_of_an_evaluation_is_enough(run: Run, folder: Path) -> None:
    """If it is of a single one: nobody guesses which one was meant."""
    names = ("abc" + "0" * 61, "abd" + "0" * 61, "abd")
    with contextlib.closing(Workplace(folder)) as place:
        keys = [dataclasses.replace(KEYS[0], evaluation=name) for name in names]
        list(place.run(keys, lambda *_: Outcome("concluded", (), {"success": True})))
    asked = ("extend", "F1", "--hours", "1", "--reason", "x", "--evaluation")
    for beginning, meant in (("abc", names[0]), ("abd0", names[1]), ("abd", names[2])):
        assert run(*asked, beginning)[0] == 0
        assert recorded(folder)[-1]["evaluation"] == meant
    lines = recorded(folder)
    assert run(*asked, "ab")[::2] == (1, "error: more than one evaluation begins with ab\n")
    assert run(*asked, "b")[::2] == (1, "error: there is no such evaluation in this folder\n")
    assert recorded(folder) == lines
    assert run(*asked[:-1])[0] == 0
    assert recorded(folder)[-1]["evaluation"] == names[2]


def test_a_person_chooses_the_configurations_of_a_report(
    run: Run, folder: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    chosen = []

    class Page:
        def __init__(self, *arguments: Any) -> None:
            chosen.append(arguments[5])

        def page(self) -> str:
            return ""

    monkeypatch.setattr(commands, "Report", Page)
    stopped(folder)
    assert run("report")[0] == 0
    options = ("--configuration", "one@abc", "--configuration", "another@def")
    assert run("report", *options)[0] == 0
    assert chosen == [[], ["one@abc", "another@def"]]


def test_what_is_private_goes_out_of_the_folder_only_in_a_file(run: Run, folder: Path) -> None:
    stopped(folder)
    file = folder.parent / "private.tar.gz"
    assert run("pack", str(file))[0] == 0
    assert file.stat().st_size > 100
    status, _, error = run("pack", str(commands.CHECKOUT / "private.tar.gz"))
    assert (status, "not for the repository" in error) == (1, True)
