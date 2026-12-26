"""Whatever the triage says of the model of reference, the page is whole (plan, 4 and 11.3).

That no small model goes on is a result, and it is then that the page is read to know what the
hardware could not do. It is not the same as a triage that did not end.
"""

from collections.abc import Callable, Iterator, Mapping
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import pytest
from conftest import CONFIRMED
from docgen_eval import evaluation as record
from docgen_eval.evaluation import Key, Outcome
from docgen_eval.journal import JournalError
from docgen_eval.phases import PHASES, Candidates, Phase, PhaseError, Phases
from docgen_eval.provider import NOT_LOADED, OUT_OF_MEMORY
from docgen_eval.report import Report
from test_configurations import ONE as FIRST
from test_configurations import OTHER as SECOND
from test_configurations import Page, Record, about, sections, whole
from test_phase_time import Clock
from test_report import FROZEN, STEPS, step, task

CANDIDATES = Candidates(small=("s", "t", "u"), medium=("big", "bigger"))
ONE, TWO = FROZEN.development[:2]
"""The cases of F1."""
TIME = "hardware: no execution ended in time"
NOBODY = "no small model finishes a task in this hardware"
NONE = "Modelo de referência: **nenhum**."

type End = dict[str, Any]
type Answers = Callable[[str, str], End | str]
"""What a model gives for a case, or the cause that interrupts all of its attempts."""


def lost(why: str = OUT_OF_MEMORY) -> End:
    """The model does not fit in this hardware."""
    end = {"success": False, "situation": "wrong", "origin": "hardware", "stoppedBy": "hardware"}
    return {**end, "task": None, "failure": why, "ended": "not begun", "defects": []}


def late() -> End:
    """The task was still going on when its time ended."""
    end = {"ended": "time", "situation": "wrong", "origin": "hardware", "stoppedBy": "evaluator"}
    return {**task(False, 1800), **end}


def right(*_: str) -> End:
    return task(True, 60)


def nobody(why: Mapping[str, End] | None = None) -> Answers:
    """No small model goes on, each one for its reason. The medium ones do something."""

    def answers(model: str, _: str) -> End:
        if model in CANDIDATES.small:
            return (why or {}).get(model, lost())
        return task(model == "big", 900)

    return answers


def out(why: str, where: str = "A processor") -> str:
    """What the page says of a model that this hardware eliminated."""
    return f"não termina neste hardware: {why} ({where}, 4 núcleos, 16 GiB, sem GPU detectada)"


class Evaluation(Record):
    """Goes through the phases as a session does, on more than one computer if it is asked to."""

    def __init__(self, folder: Path) -> None:
        super().__init__(folder)
        self.candidates = CANDIDATES
        self.commit = FIRST
        self.processor: Callable[[str, str], str] = lambda *_: "A processor"
        self.took = timedelta()
        self.began: list[Key] = []
        self._cuts = 0
        self.plan = Phases(
            *("e1", self.place.executions, FROZEN, tuple(STEPS), CANDIDATES),
            lambda model, controlled: whole(self._facts(model, controlled)),
        )

    def _facts(self, model: str, controlled: bool, **others: str) -> dict[str, Any]:
        return about(model, controlled=controlled, commit=self.commit, **others)

    def run(self, phase: Phase, answers: Answers, stop: int | None = None) -> None:
        """A phase, or only its first attempts."""

        def execute(key: Key, _: Path) -> Outcome:
            self.began.append(key)
            Clock.at += self.took
            model = key.configuration.partition("@")[0]
            end = step(key.case, True) if key.case in STEPS else answers(model, key.case)
            if isinstance(end, str):
                # Each one has another cause, so what ends is the execution and not the evaluation.
                self._cuts += 1
                return Outcome("interrupted", (f"provider: {end}{'x' * self._cuts}",))
            where = self.processor(model, key.case)
            said = self._facts(model, key.set == "controlled", processor=where)
            line = {"facts": self.known.add(said), "firstRequest": "same", **CONFIRMED}
            return Outcome("concluded", (), {**end, **line})

        for number, _ in enumerate(
            self.plan.run(phase, lambda keys: self.place.run(keys, execute)), 1
        ):
            if number == stop:
                break

    def triage(self, answers: Answers) -> Page:
        for phase in ("F1", "F2"):
            self.run(phase, answers)
        return self.page()

    def page(self, *others: Any) -> Page:
        args = (self.place.executions, self.known, "e1", FROZEN, self.candidates, *others)
        return sections(Report(*args).page())


@pytest.fixture(autouse=True)
def _clock(monkeypatch: pytest.MonkeyPatch) -> None:
    """Only moves when an execution says so."""
    Clock.at = datetime(2026, 12, 25, tzinfo=UTC)
    monkeypatch.setattr(record, "datetime", Clock)


@pytest.fixture
def evaluation(tmp_path: Path) -> Iterator[Evaluation]:
    evaluation = Evaluation(tmp_path / "eval")
    yield evaluation
    evaluation.place.close()


def rows(page: Page) -> dict[str, list[str]]:
    """How many of the executions of each phase have a result, and how many are still to run."""
    return {row[0]: row[1:3] for row in page["Fases"] if row[0] in PHASES}


def reference(page: Page) -> str:
    """The page always says something of it, and only once."""
    [said] = [row[0] for row in page["Fases"] if row[0].startswith("Modelo de referência:")]
    return said


def standing(page: Page) -> dict[str, list[str]]:
    """Of each model: its group, its results, the right ones, and what became of it."""
    _, *found = (row for row in page["Situação dos modelos"] if len(row) > 1)
    return {row[0].strip("`"): row[1:] for row in found}


def became(page: Page, *models: str) -> list[str]:
    return [standing(page)[model][-1] for model in models]


DOES_NOT_APPLY = {phase: ["não se aplica", "—"] for phase in ("F2", "F3", "F4")}


# ---------- no small model goes on ----------


@pytest.mark.parametrize(
    ("end", "reason", "said"),
    [
        (lost(OUT_OF_MEMORY), OUT_OF_MEMORY, "falta memória"),
        (lost(NOT_LOADED), NOT_LOADED, "o modelo não carrega"),
        (late(), TIME, "nenhuma execução terminou a tempo"),
    ],
)
def test_the_page_is_whole_when_no_small_model_goes_on(
    evaluation: Evaluation, end: End, reason: str, said: str
) -> None:
    """There was no page at all then: no small model finishes a task in this hardware."""
    evaluation.run("F1", nobody(dict.fromkeys(CANDIDATES.small, end)))
    page = evaluation.page()
    assert rows(page) == {"F1": ["10 de 10", "0"], **DOES_NOT_APPLY}
    assert reference(page).startswith(f"{NONE} Todos os pequenos foram eliminados na F1")
    # Why each one is out, in the words of the record and in the ones of who reads.
    eliminated = [row[0] for row in page["Fases"] if "não segue" in row[0]]
    assert eliminated == [f"- `{model}` não segue: {reason}." for model in CANDIDATES.small]
    assert became(page, *CANDIDATES.small) == [out(said)] * 3
    # All that F1 had is there, with the hardware that it was.
    assert [(row[0], *row[1:4]) for row in page["Triagem"][1:]] == [
        *((f"`{model}`", "2", "2", "0") for model in CANDIDATES.small),
        *(("`big`", "2", "2", "2"), ("`bigger`", "2", "2", "0")),
    ]
    assert ["Máquinas", "A processor, 4 núcleos, 16 GiB, sem GPU detectada"] in page[
        "O que foi avaliado"
    ]
    assert {"Certas em cada caso", "Mapa das falhas", "Parâmetros"} <= page.keys()
    # And nothing of what nobody measured.
    assert not {"Linha de base do produto", "Linha de base controlada"} & page.keys()


def test_each_model_is_out_for_its_own_reason(evaluation: Evaluation) -> None:
    evaluation.run("F1", nobody({"s": lost(), "t": lost(NOT_LOADED), "u": late()}))
    page = evaluation.page()
    assert became(page, "s", "t", "u") == [
        *(out("falta memória"), out("o modelo não carrega")),
        out("nenhuma execução terminou a tempo"),
    ]
    assert [row[0] for row in page["Fases"] if "não segue" in row[0]] == [
        f"- `s` não segue: {OUT_OF_MEMORY}.",
        f"- `t` não segue: {NOT_LOADED}.",
        f"- `u` não segue: {TIME}.",
    ]


def test_the_page_is_whole_when_no_model_did_anything(evaluation: Evaluation) -> None:
    """Not even the medium ones: there is no time, no answer and no request to show."""
    evaluation.run("F1", lambda *_: lost())
    page = evaluation.page()
    assert reference(page).startswith(NONE)
    assert set(became(page, *standing(page))) == {out("falta memória")}
    assert len(page["Mapa das falhas"][1:]) == 5


def test_a_medium_model_does_not_take_the_place_of_a_small_one(evaluation: Evaluation) -> None:
    """The reference is a small model. What comes after F1 for the others, the author decides
    (plan, 4, 11.2 and 15)."""
    evaluation.run("F1", nobody())
    page = evaluation.page()
    assert reference(page).startswith(NONE)
    assert "decisão do autor" in reference(page)
    assert standing(page)["big"] == ["médio", "2 de 2", "2", "terminou a F1"]
    assert became(page, "bigger") == ["terminou a F1, sem nenhuma tarefa certa"]


def test_what_needs_a_reference_still_does_not_begin(evaluation: Evaluation) -> None:
    page = evaluation.triage(nobody())
    assert len(evaluation.began) == 10  # F2 had nothing to run
    for phase in ("F3", "F4"):
        with pytest.raises(PhaseError, match=NOBODY):
            evaluation.run(phase, right)  # type: ignore[arg-type]
    with pytest.raises(PhaseError, match=NOBODY):
        evaluation.plan.reference()
    assert len(evaluation.began) == 10
    assert evaluation.page() == page


@pytest.mark.parametrize(("minutes", "late"), [(13.5, False), (20, True)])
def test_the_time_of_a_phase_is_said_also_without_a_reference(
    evaluation: Evaluation, minutes: float, late: bool
) -> None:
    """F3 ran, all of its time or more than it. Then a defect took back what had chosen the
    model, and with the correction it did not fit."""
    evaluation.triage(lambda model, _: right() if model == "s" else lost())
    evaluation.took = timedelta(minutes=minutes)
    if late:
        with pytest.raises(PhaseError, match="F3 took more than the time it has"):
            evaluation.run("F3", right)
    else:
        evaluation.run("F3", right)
    evaluation.took = timedelta()
    first = next(key for key in evaluation.began if key.configuration.startswith("s@"))
    evaluation.place.executions.void([first], "a defect")
    evaluation.run("F1", lambda *_: lost())
    page = evaluation.page()
    hours = {row[0]: row[3] for row in page["Fases"] if row[0] in PHASES}
    assert (rows(page)["F3"], hours["F3"]) == (
        ["não se aplica", "—"],
        f"3,{7 if late else 6} de 3,6",
    )
    assert any("F3 gastou o tempo" in row[0] for row in page["Fases"]) == late


# ---------- it is not the same as what is still to be done ----------


def test_who_did_not_run_yet_is_not_who_is_out(evaluation: Evaluation) -> None:
    evaluation.run("F1", nobody(), stop=2)
    page = evaluation.page()
    assert rows(page)["F1"] == ["2 de 10", "8"]
    assert rows(page)["F3"] == rows(page)["F4"] == ["espera a F1", "—"]
    assert reference(page) == "Modelo de referência: ainda não há. A F1 não terminou."
    assert became(page, "s", "t") == [out("falta memória")] * 2
    assert standing(page)["u"] == ["pequeno", "0 de 8", "—", "ainda não avaliado"]
    assert standing(page)["big"] == ["médio", "0 de 2", "—", "ainda não avaliado"]


def test_there_is_no_reference_before_the_triage_ends(evaluation: Evaluation) -> None:
    """The best model until now may not be the best one in the end."""
    evaluation.run("F1", right)
    evaluation.run("F2", right, stop=4)
    page = evaluation.page()
    assert rows(page)["F2"] == ["4 de 18", "14"]
    assert rows(page)["F3"] == rows(page)["F4"] == ["espera a F2", "—"]
    assert reference(page) == "Modelo de referência: ainda não há. A F2 não terminou."
    assert standing(page)["s"] == ["pequeno", "4 de 8", "4", "avaliação parcial: 4 por rodar"]
    assert became(page, "t", "u") == ["avaliação parcial: 5 por rodar"] * 2
    with pytest.raises(PhaseError, match="F2 did not end"):
        evaluation.plan.reference()


def test_all_the_small_ones_may_be_out_before_f1_ends(evaluation: Evaluation) -> None:
    """What F1 still has to run changes nothing for them, and the page says that there is more."""
    evaluation.run("F1", nobody(), stop=3)
    page = evaluation.page()
    assert rows(page) == {"F1": ["3 de 10", "7"], **DOES_NOT_APPLY}
    assert reference(page).startswith(NONE)
    assert reference(page).endswith("A F1 ainda tem 7 execuções por rodar.")
    assert became(page, "big") == ["ainda não avaliado"]


def test_who_gets_nothing_right_is_not_who_does_not_fit(evaluation: Evaluation) -> None:
    """0% is a result as well, and the baseline goes on with it (plan, 11.3)."""

    def answers(model: str, _: str) -> End:
        return lost() if model == "s" else task(False, 60 if model == "u" else 90)

    page = evaluation.triage(answers)
    assert reference(page) == "Modelo de referência: `u`."
    assert rows(page)["F3"] == ["0 de 16", "16"]
    assert became(page, "s") == [out("falta memória")]
    nothing = ["pequeno", "8 de 8", "0", "terminou a triagem, sem nenhuma tarefa certa"]
    assert standing(page)["t"] == standing(page)["u"] == nothing
    rates = {row[0]: row[4] for row in page["Triagem"][1:]}
    assert rates["`t`"].startswith("**0%**")


def test_one_small_model_is_enough(evaluation: Evaluation) -> None:
    def answers(model: str, case: str) -> End:
        return task(case != ONE, 60) if model == "t" else lost()

    for phase in PHASES:
        evaluation.run(phase, answers)
    page = evaluation.page()
    assert reference(page) == "Modelo de referência: `t`."
    assert rows(page) == {
        **{"F1": ["10 de 10", "0"], "F2": ["6 de 6", "0"]},
        **{"F3": ["16 de 16", "0"], "F4": ["50 de 50", "0"]},
    }
    assert standing(page)["t"] == ["pequeno", "8 de 8", "7", "terminou a triagem"]


def test_a_model_without_any_result_is_not_the_reference(evaluation: Evaluation) -> None:
    """All of its attempts were interrupted, so nothing eliminated it. As the only one left, it
    became the best of the triage with nothing to show."""
    page = evaluation.triage(lambda model, _: "cut" if model == "s" else lost())
    assert reference(page).startswith(f"{NONE} Nenhum dos que seguiram tem um resultado: `s`.")
    assert rows(page)["F2"] == ["0 de 6", "0"]
    assert rows(page)["F3"] == rows(page)["F4"] == ["não se aplica", "—"]
    without = ["pequeno", "0 de 8", "—", "sem resultado: as tentativas acabaram"]
    assert standing(page)["s"] == without
    with pytest.raises(PhaseError, match="no result of s"):
        evaluation.run("F3", right)


def test_a_case_without_a_result_is_said(evaluation: Evaluation) -> None:
    def answers(model: str, case: str) -> End | str:
        return "cut" if (model, case) == ("s", TWO) else task(model == "s", 60)

    page = evaluation.triage(answers)
    assert reference(page) == "Modelo de referência: `s`."
    with_one_less = ["pequeno", "7 de 8", "7", "terminou a triagem, com 1 caso sem resultado"]
    assert standing(page)["s"] == with_one_less


# ---------- more than one computer, DocGen or list ----------


def test_the_page_says_which_computer_was_not_enough(evaluation: Evaluation) -> None:
    """The evaluation went on in another one, where the other models ended their tasks."""
    evaluation.processor = lambda model, _: "Small one" if model == "s" else "Large one"
    page = evaluation.triage(
        lambda model, _: lost() if model == "s" else task(True, 60 if model == "u" else 90)
    )
    assert reference(page) == "Modelo de referência: `u`."
    assert became(page, "s", "t") == [out("falta memória", "Small one"), "terminou a triagem"]


def test_a_model_may_fit_in_one_computer_and_not_in_the_other(evaluation: Evaluation) -> None:
    """The rule takes it out all the same, and the page says where that is true."""
    evaluation.processor = lambda _, case: "Small one" if case == ONE else "Large one"
    evaluation.run(
        "F1",
        lambda model, case: lost() if case == ONE and model in CANDIDATES.small else right(),
    )
    page = evaluation.page()
    assert reference(page).startswith(NONE)
    where = out("falta memória", "Small one")
    assert standing(page)["s"] == ["pequeno", "2 de 2", "1", where]
    assert "não diz nada de outro" in page["Situação dos modelos"][-1][0]


def test_each_docgen_has_its_own_reference(evaluation: Evaluation) -> None:
    evaluation.triage(nobody(dict.fromkeys(CANDIDATES.small, late())))
    evaluation.commit = SECOND
    page = evaluation.triage(lambda model, _: task(model == "t", 60))
    found = [row[:3] for row in page["Fases"] if row[0] in PHASES]
    assert found == [
        ["F1", "10 de 10", "0"],
        *([phase, *said] for phase, said in DOES_NOT_APPLY.items()),
        *(["F1", "10 de 10", "0"], ["F2", "18 de 18", "0"]),
        *(["F3", "0 de 16", "16"], ["F4", "0 de 50", "50"]),
    ]
    one, two = [row[0] for row in page["Fases"] if row[0].startswith("Modelo")]
    assert one.startswith(NONE)
    assert two == "Modelo de referência: `t`, DocGen `222222222222`."
    models = page["Situação dos modelos"]
    assert [row for row in models if row[0].startswith("DocGen")] == [
        ["DocGen `111111111111`:"],
        ["DocGen `222222222222`:"],
    ]
    slow = out("nenhuma execução terminou a tempo")
    assert ["`t`, DocGen `111111111111`", "pequeno", "2 de 2", "0", slow] in models
    assert ["`t`, DocGen `222222222222`", "pequeno", "8 de 8", "8", "terminou a triagem"] in models


def test_a_model_that_left_the_list_is_still_said(evaluation: Evaluation) -> None:
    """Its results are in the other tables, and the phases are of the models of the list."""
    evaluation.run("F1", right)
    evaluation.candidates = Candidates(small=("s", "t"), medium=("big",))
    page = evaluation.page()
    assert rows(page)["F1"] == ["6 de 6", "0"]
    assert "`u`" in [row[0] for row in page["Triagem"]]
    for model in ("u", "bigger"):
        assert standing(page)[model] == ["fora da lista", "—", "—", "não entra nas fases"]


# ---------- when no rule decides ----------


def test_a_tie_that_nothing_decides_waits_for_the_author(evaluation: Evaluation) -> None:
    evaluation.processor = lambda model, _: f"Computer of {model}"
    page = evaluation.triage(lambda model, _: task(model != "u", 60))
    said = reference(page)
    assert said.startswith("Modelo de referência: **sem decisão**. `s` e `t` empataram")
    assert said.endswith("Quem decide é o autor.")
    assert rows(page)["F3"] == rows(page)["F4"] == ["espera o autor", "—"]
    assert became(page, "s", "t") == ["terminou a triagem"] * 2


def test_a_triage_partly_in_the_video_card_waits_for_the_author(evaluation: Evaluation) -> None:
    def answers(model: str, case: str) -> End:
        video = 100 if (model, case) in {("s", ONE), ("t", TWO)} else 0
        return task(True, 60, load={"bytes": 100, "video_bytes": video})

    page = evaluation.triage(answers)
    assert reference(page).startswith("Modelo de referência: **sem decisão**. Na triagem, a placa")
    assert "`s` e `t`" in reference(page)
    assert rows(page)["F3"] == rows(page)["F4"] == ["espera o autor", "—"]


# ---------- what is wrong is not taken for a missing reference ----------


class Defect(Exception):
    pass


@pytest.mark.parametrize("error", [Defect("of the evaluator"), PhaseError("of another kind")])
@pytest.mark.parametrize("broken", ["ends", "pending", "survivors", "eliminated", "hours"])
def test_any_other_error_stops_the_page(
    evaluation: Evaluation, monkeypatch: pytest.MonkeyPatch, broken: str, error: Exception
) -> None:
    evaluation.run("F1", nobody())

    def breaks(*_: object) -> None:
        raise error

    monkeypatch.setattr(Phases, broken, breaks)
    with pytest.raises(type(error), match=str(error)):
        evaluation.page()


@pytest.mark.parametrize("missing", ["failure", "success", "facts"])
def test_a_result_with_something_missing_stops_the_page(
    evaluation: Evaluation, missing: str
) -> None:
    evaluation.run("F1", nobody(), stop=3)
    key = next(key for key in evaluation.plan.keys("F1") if key not in evaluation.began)
    end = {**right(), "facts": evaluation.known.add(about("big")), **CONFIRMED}
    del end[missing]
    executions = evaluation.place.executions
    executions.end(key, executions.begin(key), "concluded", **end)
    with pytest.raises((KeyError, JournalError)):
        evaluation.page()
