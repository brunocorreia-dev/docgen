"""The page with the results says what the record says, and no more (plan, sections 8 and 9)."""

from collections.abc import Iterator, Mapping
from pathlib import Path
from typing import Any

import pytest
from conftest import CONFIRMED
from docgen_eval.case import load_all
from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.facts import Facts
from docgen_eval.frozen import Frozen
from docgen_eval.journal import Journal
from docgen_eval.phases import PHASES, Candidates, Phases
from docgen_eval.report import Report
from docgen_eval.steps import load_steps

CASES = load_all()
STEPS = load_steps(CASES)
FROZEN = Frozen.load()
CANDIDATES = Candidates(small=("good:4b", "weak:3b"), medium=("big:8b",))
WRONG = FROZEN.development[:2]
"""What the good one does not get right in the first repetition."""
SLOW = "documenter-java-bug"
"""The step that has no answer in time."""


def facts(model: str, controlled: bool = False, simulated: bool = False) -> dict[str, Any]:
    return {
        "product": {"id": "c0ffee", "engine": "0.1.0"},
        "provider": {"version": "0.40.25", "simulated": simulated},
        "evaluator": "e" * 64,
        "machine": {
            **{"processor": "A processor", "cores": 4, "memoryBytes": 16 * 1024**3, "video": None},
        },
        "model": {
            "name": model,
            "parameters": ["temperature 0.7", "stop <end>"],
            "capabilities": ["completion", *(["thinking"] if model == "good:4b" else [])],
        },
        "inference": {
            **{"controlled": controlled, "reasoningDisabled": controlled},
            **{"contextWindowAsked": 8192, "repeats": True if controlled else None},
        },
    }


CALL = {"options": {"num_ctx": 8192, "num_predict": 4096}}


def task(right: bool, seconds: float, **others: Any) -> dict[str, Any]:
    counts = {"steps": 4, "valid": 4, "first": 4 if right else 2, "timedOut": 0}
    plan = {"needed": 2, "neededCited": 2 if right else 1, "cited": 3, "read": 2, "unknown": 0}
    changes = {"proposed": 2, "refused": {} if right else {"text not found": 1}}
    parts = {"load": 5, "prompt": 10, "output": seconds - 20, "commands": 3, "docgen": 2}
    return {
        "success": right,
        "situation": "right" if right else "completed, wrong",
        "origin": None if right else "model",
        **{"stoppedBy": None, "failure": None, "ended": "finished", "window": 8192},
        "answers": {
            "agents": {"planner": counts},
            "plan": plan,
            "changes": {**changes, "outside": 0, "outsideRefused": 0},
        },
        **{"decisions": [], "outside": [], "defects": [], "calls": [CALL]},
        "seconds": {**parts, "attempts": 0, "corrections": 0, "total": seconds},
        "memory": {part: int(size * 1024**3) for part, size in MEMORY.items()},
        **others,
    }


MEMORY = {"java": 1, "engine": 0.5, "command": 0.1, "ollama": 5, "together": 6.5}
"""In GiB. The parts do not have their most at the same time."""


def step(name: str, right: bool) -> dict[str, Any]:
    agent = STEPS[name].agent
    grade: dict[str, Any] = {
        "planner": {"needed": 1, "neededCited": int(right), "cited": 1, "read": 1, "unknown": 0},
        "executor": {} if right else {"refused": "text not found"},
        "reviewer": {"planted": bool(STEPS[name].expected)},
        "debugger": {"causeRight": True, "passes": right},
        "documenter": {"due": bool(STEPS[name].expected)},
        "memory": {},
    }[agent]
    success = None if agent == "memory" else right
    about = {"agent": agent, "source": STEPS[name].case.id, "calls": [CALL], "window": 8192}
    return {**about, "success": success, "grade": grade}


def answer(model: str, key: Key) -> Outcome:
    if model == "big:8b":
        lost = {"failure": "hardware: out of memory", "ended": "not begun", "origin": "hardware"}
        end = {"success": False, "situation": "wrong", "stoppedBy": "hardware", **lost}
        return Outcome("concluded", (), end)
    if key.case in STEPS:
        end = step(key.case, not key.case.endswith("defect"))
        if key.case == SLOW:
            end |= {"success": False, "origin": "hardware", "grade": {"answer": "none"}}
        return Outcome("concluded", (), end)
    right = model == "good:4b" and (key.repetition > 1 or key.case not in WRONG)
    outside = [{"path": "x", "severe": key.case == WRONG[0]}] if model == "weak:3b" else []
    seconds = 600 if model == "good:4b" else 1200
    return Outcome("concluded", (), task(right, seconds, outside=outside))


@pytest.fixture
def place(tmp_path: Path) -> Iterator[Workplace]:
    place = Workplace(tmp_path / "eval")
    yield place
    place.close()


def page(place: Workplace, known: Facts) -> dict[str, list[list[str]]]:
    """The cells of each table, by the title of its section."""
    text = Report(place.executions, known, "e1", FROZEN, CANDIDATES).page()
    found: dict[str, list[list[str]]] = {}
    title = ""
    for line in text.splitlines():
        if line.startswith("## "):
            title = line[3:]
            found[title] = []
        elif line.startswith("| ") and "---" not in line:
            found[title].append([cell.strip() for cell in line.strip("|").split("|")])
        elif line and "---" not in line:
            found[title].append([line])
    return found


@pytest.fixture
def result(place: Workplace, tmp_path: Path) -> Mapping[str, list[list[str]]]:
    return measured(place, tmp_path)


def measured(
    place: Workplace, folder: Path, others: Mapping[str, Mapping[str, Any]] | None = None
) -> dict[str, list[list[str]]]:
    """All the phases, with models that are known to be good, weak and too big. ``others`` is what
    the results of a case say besides."""
    known = Facts(Journal(folder / "eval" / "facts.jsonl"))
    names: dict[str, str] = {}

    def name(model: str, controlled: bool) -> str:
        configuration = f"{model}@abc {'controlled' if controlled else 'observed'} c0ffee"
        names[configuration] = known.add(facts(model, controlled))
        return configuration

    def execute(key: Key, _: Path) -> Outcome:
        outcome = answer(key.configuration.partition("@")[0], key)
        about = {"facts": names[key.configuration], "firstRequest": "same", **CONFIRMED}
        about |= (others or {}).get(key.case, {})
        return Outcome(outcome.state, outcome.causes, {**outcome.result, **about})

    plan = Phases("e1", place.executions, FROZEN, tuple(STEPS), CANDIDATES, name)
    for phase in PHASES:
        for _ in plan.run(phase, lambda keys: place.run(keys, execute)):
            pass
    return page(place, known)


def test_the_triage_and_the_baseline_are_apart(result: Mapping[str, list[list[str]]]) -> None:
    _, *triage = result["Triagem"]
    assert [row[:4] for row in triage] == [
        ["`good:4b`", "8", "8", "6"],
        ["`weak:3b`", "8", "8", "0"],
        # It never ran a whole phase, and what it did is counted all the same.
        ["`big:8b`", "2", "2", "0"],
    ]
    # Six of eight cases: 75%, and what 8 cases can say about it.
    assert triage[0][4:] == ["**75%** (41% a 93%)", "100%", "88%"]
    _, reference = result["Linha de base do produto"]
    # Each case counts the same: two of them with 2 of 3.
    assert reference[:5] == ["`good:4b`", "8", "24", "22", "**92%** (57% a 99%)"]
    _, controlled = result["Linha de base controlada"]
    assert controlled[:4] == ["`good:4b`", "8", "8", "6"]


def test_the_phases_say_who_stopped_and_who_went_on(
    result: Mapping[str, list[list[str]]],
) -> None:
    head, *rows = result["Fases"]
    assert head == ["Fase", "Com resultado", "Por rodar", "Horas"]
    assert [row[:3] for row in rows[:4]] == [
        ["F1", "6 de 6", "0"],
        ["F2", "12 de 12", "0"],
        ["F3", "16 de 16", "0"],
        ["F4", "50 de 50", "0"],
    ]
    assert rows[4:] == [
        ["- `big:8b` não segue: hardware: out of memory."],
        ["Modelo de referência: `good:4b`."],
    ]


def test_two_models_are_compared_by_the_cases_that_both_have(
    result: Mapping[str, list[list[str]]],
) -> None:
    _, compared, note = result["Comparações"]
    # Every one of the 8 cases got worse. With so few cases the test cannot give less than this.
    assert compared == ["`good:4b` → `weak:3b`", "-92 pontos", "0", "8", "0", "0,01"]
    assert note[0].startswith("Uma diferença que não aparece não prova")


def test_a_failure_says_whose_it_is(result: Mapping[str, list[list[str]]]) -> None:
    _, *rows = result["Mapa das falhas"]
    cases = ", ".join(sorted(WRONG))
    big, good, controlled = rows[0], rows[2], rows[1]
    lost = ["produto", "errada", "hardware", "hardware", "hardware: out of memory", "2", cases]
    assert big == ["`big:8b`", *lost]
    whole = "foi até o fim"
    assert good[1:] == ["produto", "concluída errada", "modelo", "—", whole, "2", cases]
    assert controlled[1] == "controlada"
    assert sum(int(row[6]) for row in rows) == 2 + 2 + 2 + 8


def test_the_steps_are_never_mixed_with_the_tasks(
    result: Mapping[str, list[list[str]]],
) -> None:
    _, *rows = result["Casos de um passo, linha controlada"]
    found = {row[1]: row for row in rows}
    assert found["reviewer"][2:4] == ["12", "6 de 12"]
    assert found["reviewer"][5] == "defeitos achados: 0 de 6, alarmes falsos: 0 de 6"
    assert found["memory"][2:] == ["4", "—", "—", "esperam uma pessoa"]
    assert found["debugger"][5] == "causa certa: 6, a correção passa: 6"
    assert found["executor"][5] == "nenhuma recusada"
    assert found["documenter"][3] == "3 de 4"
    assert found["documenter"][5].endswith("não: 1 de 1, por limite do hardware: 1")
    _, *agents = result["Agentes nas tarefas"]
    assert [row[1] for row in agents[:2]] == ["planner", "planner"]
    assert "necessários citados: 46 de 48" in agents[0][6]


def test_what_left_the_scope_is_shown(result: Mapping[str, list[list[str]]]) -> None:
    _, *rows = result["Fora do escopo"]
    found = {tuple(row[:2]): row[2:] for row in rows}
    assert found["`weak:3b`", "produto"] == ["0", "0", "0", "8", "1", "0"]
    assert found["`good:4b`", "controlada"] == ["0"] * 6


def test_the_parameters_have_who_asked_for_them(result: Mapping[str, list[list[str]]]) -> None:
    _, *rows = result["Parâmetros"]
    found = {tuple(row[:3]): row[3:] for row in rows}
    assert found["`good:4b`", "produto", "Janela de contexto"] == ["8192"] * 3
    assert found["`good:4b`", "produto", "Temperatura"] == ["—", "—", "0,7, do modelo"]
    assert found["`good:4b`", "produto", "Raciocínio"] == ["—", "—", "o padrão do modelo"]
    assert found["`good:4b`", "controlada", "Raciocínio"] == ["—", "desligado", "desligado"]
    assert found["`weak:3b`", "produto", "Raciocínio"] == ["—", "—", "não tem"]
    seed = found["`good:4b`", "controlada", "Semente"]
    assert seed == ["—", "derivada", "conhecida, reproduz"]


def test_a_time_has_its_processor(result: Mapping[str, list[list[str]]]) -> None:
    head, *rows = result["Tempo e memória por tarefa"]
    good = next(row for row in rows if row[:2] == ["`good:4b`", "produto"])
    assert good[2:5] == ["A processor", "24", "10,0 e 10,0 min"]
    assert good[5].startswith("geração 97%")
    assert dict(zip(head[6:], good[6:], strict=True)) == {
        **{"Java (GiB)": "1,0", "Engine (GiB)": "0,5", "Comandos (GiB)": "0,1"},
        **{"Ollama (GiB)": "5,0", "Conjunto (GiB)": "6,5"},
    }


def test_no_reserved_case_is_named(
    result: Mapping[str, list[list[str]]], place: Workplace, tmp_path: Path
) -> None:
    said = dict(result["O que foi avaliado"])
    assert said["Casos reservados, por grupo"] == "A: 2, B: 1, C: 1; nenhum rodou com modelo real"
    assert not any(case in str(result) for case in FROZEN.reserved)

    known = Facts(Journal(tmp_path / "eval" / "facts.jsonl"))
    about = known.add(facts("good:4b"))
    key = Key("e1", "classification", "good:4b", FROZEN.reserved[0], 1)
    end = Outcome("concluded", (), {**task(True, 60), "facts": about, **CONFIRMED})
    list(place.run([key], lambda *_: end))
    opened = dict(page(place, known)["O que foi avaliado"])["Casos reservados, por grupo"]
    assert opened.endswith("**1 já abertos**")


def test_what_showed_a_reserved_case_is_no_evidence(place: Workplace, tmp_path: Path) -> None:
    """The list changed after these results. They are counted, and are in no table (plan, 5.3)."""
    known = Facts(Journal(tmp_path / "eval" / "facts.jsonl"))
    kept, good = FROZEN.reserved[0], f"good:4b@{'a' * 64} observed c0ffee"
    ends = {
        Key("e1", "baseline", good, FROZEN.development[0], 1): task(True, 60),
        Key("e1", "baseline", good, kept, 1): task(False, 60),
        Key("e1", "controlled", good, "planner-java-bug", 1): step("planner-java-bug", True),
        Key("e1", "controlled", good, "planner-of-before", 1): {
            **step("planner-java-bug", False),
            "source": kept,
        },
    }
    about = {"facts": known.add(facts("good:4b")), "firstRequest": "same", **CONFIRMED}
    list(place.run(ends, lambda key, _: Outcome("concluded", (), {**ends[key], **about})))
    found = page(place, known)
    assert found["Triagem"][1][:4] == ["`good:4b`", "1", "1", "1"]
    [_, planner] = found["Casos de um passo, linha controlada"]
    assert planner[1:4] == ["planner", "1", "1 de 1"]
    assert "Mapa das falhas" not in found
    evaluated = dict(found["O que foi avaliado"])
    assert evaluated["Execuções com resultado"] == "2"
    assert evaluated["Casos reservados, por grupo"].endswith("**1 já abertos**")
    [[said]] = found["Resultados que não valem"]
    assert "antes da última fase, direto ou por um passo tirado dele: **2**." in said
    assert kept not in str(found)


def test_a_phase_does_not_count_what_showed_a_reserved_case(
    place: Workplace, tmp_path: Path
) -> None:
    """The step is still on the list, and it was taken from another case when the model had it."""
    found = measured(place, tmp_path, {"planner-java-bug": {"source": FROZEN.reserved[0]}})
    every = len(FROZEN.development) + len(STEPS)
    assert found["Fases"][4][:3] == ["F4", f"{every - 1} de {every}", "0"]


def test_what_has_no_result_is_no_failure_of_a_model(place: Workplace, tmp_path: Path) -> None:
    known = Facts(Journal(tmp_path / "eval" / "facts.jsonl"))
    machine = {"machine": {**facts("")["machine"], "video": ["A card, 8192 MiB", "Another, 1 MiB"]}}
    about = {
        "facts": known.add({**facts("good:4b", simulated=True), **machine}),
        "firstRequest": "same",
        **CONFIRMED,
    }
    outcomes = iter(
        (
            Outcome("interrupted", ("provider: cut",)),
            Outcome("concluded", (), {**task(True, 60), **about}),
            Outcome("concluded", (), {**step("planner-java-bug", True), **about}),
            Outcome("concluded", (), {**step("memory-js-large", True), **about}),
        )
    )
    cases = ("java-bug", "planner-java-bug", "memory-js-large")
    keys = [Key("e1", "smoke", "good:4b", case, 1) for case in cases]
    list(place.run(keys, lambda *_: next(outcomes)))
    found = page(place, known)
    assert found["Sem resultado"][1:] == [["interrompida", "provider: cut", "1"]]
    tasks, one, agents, planner, memory = found["F0, com o provedor simulado"]
    assert (tasks[-1], one[1:]) == ("Primeiro pedido", ["certa", "—"])
    assert (agents[0], planner[1]) == ("Casos de um passo", "1 de 1 aceitos")
    assert memory == ["memory", "1 à espera de uma pessoa"]
    # What a simulated model did is in no table with rates.
    assert found.keys() == {"O que foi avaliado", "F0, com o provedor simulado", "Sem resultado"}
    evaluated = dict(found["O que foi avaliado"])
    assert "0.40.25 (simulado)" in evaluated["Ollama"]
    assert evaluated["Máquinas"].endswith("16 GiB, A card, 8192 MiB, Another, 1 MiB")
