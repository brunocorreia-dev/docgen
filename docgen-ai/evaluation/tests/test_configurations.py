"""Results are together only when the same thing produced them (plan, 4, 6.4, 7.5, 8.4 and 9.1)."""

import dataclasses
from collections.abc import Callable, Iterator, Mapping, Sequence
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from conftest import CONFIRMED, MODEL
from docgen_eval import f0
from docgen_eval.evaluation import (
    EvaluationError,
    Executions,
    Key,
    Outcome,
    Workplace,
    evaluation_id,
)
from docgen_eval.facts import Facts
from docgen_eval.fake_ollama import PLAIN, FakeModel, FakeOllama
from docgen_eval.journal import Journal, JournalError
from docgen_eval.phases import PHASES, Candidates, Phases
from docgen_eval.product import Origin, Product
from docgen_eval.provider import Provider
from docgen_eval.report import Report
from docgen_eval.session import Session, Setting
from docgen_eval.simulated import server
from docgen_eval.witness import Witness
from test_report import FROZEN, STEPS, facts, step, task

A, D = "a" * 64, "d" * 64
"""Digests of a model."""
BEGINS = "0123456789ab"
"""Twelve digits, as many as an earlier version of the evaluator kept of each hash."""
ONE, OTHER = "1" * 40, "2" * 40
"""Commits of DocGen."""
CASES = FROZEN.development
CANDIDATES = Candidates(small=("s", "t"), medium=("big",))

type Page = Mapping[str, list[list[str]]]


def about(
    model: str = "s",
    *,
    digest: str = A,
    commit: str = ONE,
    controlled: bool = False,
    disabled: bool = False,
    window: int = 8192,
    clean: bool = True,
    package: str = "b" * 64,
    processor: str = "A processor",
    repeats: bool | None = None,
) -> dict[str, Any]:
    """The facts of a configuration, as a session writes them."""
    base = facts(model, controlled)
    product = {"commit": commit, "clean": clean, "package_sha256": package, "engine": "0.1.0"}
    return {
        **base,
        "product": {"id": commit if clean else f"{commit}-{package}", **product},
        "model": {**base["model"], "digest": digest, "capabilities": ["completion", "thinking"]},
        "inference": {
            **{"controlled": controlled, "reasoningDisabled": disabled},
            **{"contextWindowAsked": window, "repeats": repeats},
        },
        "machine": {**base["machine"], "processor": processor},
    }


def whole(said: Mapping[str, Any]) -> str:
    """How the record calls it."""
    inference, product = said["inference"], said["product"]
    mode = "controlled" if inference["controlled"] else "observed"
    thinking = " without reasoning" if inference["reasoningDisabled"] else ""
    model = f"{said['model']['name']}@{said['model']['digest']}"
    return f"{model} {mode}{thinking} window {inference['contextWindowAsked']} {product['id']}"


def short(said: dict[str, Any]) -> dict[str, Any]:
    """The same facts in an old record, where DocGen was called by the beginning of its commit."""
    return {**said, "product": {**said["product"], "id": said["product"]["commit"][:12]}}


class Record:
    """Writes results as the evaluator does, and reads the page."""

    def __init__(self, folder: Path) -> None:
        self.place = Workplace(folder)
        self.known = Facts(Journal(folder / "facts.jsonl"))

    def add(
        self,
        ends: Mapping[str, Mapping[str, Any]],
        said: Mapping[str, Any] | None = None,
        *,
        of: str = "baseline",
        repetition: int = 1,
        name: str | None = None,
    ) -> None:
        said = said or about()
        line = {"facts": self.known.add(said), "firstRequest": "same"}
        keys: list[Any] = [Key("e1", of, name or whole(said), c, repetition) for c in ends]  # type: ignore[arg-type]
        answers = {case: {**CONFIRMED, **end, **line} for case, end in ends.items()}
        list(self.place.run(keys, lambda key, _: Outcome("concluded", (), answers[key.case])))

    def page(self, *others: Any) -> Page:
        args = (self.place.executions, self.known, "e1", FROZEN, CANDIDATES, *others)
        return sections(Report(*args).page())


def sections(text: str) -> Page:
    """The cells of each table, by the title of its section."""
    found: dict[str, list[list[str]]] = {}
    for part in text.split("## ")[1:]:
        title, _, body = part.partition("\n")
        lines = [line for line in body.splitlines() if line and "---" not in line]
        found[title] = [
            [cell.strip() for cell in line.strip("|").split("|")] if line[0] == "|" else [line]
            for line in lines
        ]
    return found


@pytest.fixture
def record(tmp_path: Path) -> Iterator[Record]:
    record = Record(tmp_path / "eval")
    yield record
    record.place.close()


def every(right: bool = True, seconds: float = 600, **others: Any) -> dict[str, dict[str, Any]]:
    return {case: task(right, seconds, **others) for case in CASES}


def names(rows: Sequence[Sequence[str]]) -> list[str]:
    return [row[0] for row in rows]


# ---------- what keeps results apart ----------


def test_two_digests_of_a_name_are_two_models(record: Record) -> None:
    """One gets everything right and the other nothing. Together they would be a model of 50%."""
    record.add(every(True), about(digest=A))
    record.add(every(False), about(digest=D))
    _, one, other = record.page()["Triagem"]
    assert one[:5] == ["`s@aaaaaaaaaaaa`", "8", "8", "8", "**100%** (68% a 100%)"]
    assert other[:5] == ["`s@dddddddddddd`", "8", "8", "0", "**0%** (0% a 32%)"]


@pytest.mark.parametrize(
    ("change", "labels"),
    [
        ({"digest": D}, ["`s@aaaaaaaaaaaa`", "`s@dddddddddddd`"]),
        ({"commit": OTHER}, ["`s`, DocGen `111111111111`", "`s`, DocGen `222222222222`"]),
        # The same commit, with a package that may have more than what is in it.
        ({"clean": False}, ["`s`, DocGen `1111", "`s`, DocGen `1111"]),
        ({"disabled": True}, ["`s`, raciocínio não desligado", "`s`, raciocínio desligado"]),
        ({"window": 4096}, ["`s`, janela de 8192", "`s`, janela de 4096"]),
    ],
    ids=["digest", "commit", "package", "reasoning", "window"],
)
@pytest.mark.parametrize("of", ["baseline", "controlled"])
def test_what_defines_a_configuration_keeps_its_results_apart(
    record: Record, of: str, change: dict[str, Any], labels: list[str]
) -> None:
    controlled = of == "controlled"
    record.add(every(True), about(controlled=controlled), of=of)
    record.add(every(False, 1200), about(controlled=controlled, **change), of=of)
    found = record.page()
    title = "Linha de base controlada" if controlled else "Triagem"
    rows = found[title][1:]
    assert [row[1:4] for row in rows] == [["8", "8", "8"], ["8", "8", "0"]]
    assert len(set(names(rows))) == 2
    assert all(name.startswith(label) for name, label in zip(names(rows), labels, strict=True))
    # The times, the failures and what left the scope say whose they are with the same words.
    times = [row[:2] + row[3:5] for row in found["Tempo e memória por tarefa"][1:]]
    line = "controlada" if controlled else "produto"
    assert times == [
        [names(rows)[0], line, "8", "10,0 e 10,0 min"],
        [names(rows)[1], line, "8", "20,0 e 20,0 min"],
    ]
    assert names(found["Mapa das falhas"][1:]) == [names(rows)[1]]
    assert names(found["Fora do escopo"][1:]) == names(rows)
    assert {name for name, *_ in found["Parâmetros"][1:]} == set(names(rows))


@pytest.mark.parametrize(
    "change",
    [
        {"processor": "Another processor"},
        # Two builds of a commit are not the same bytes, and are the same DocGen.
        {"package": "c" * 64},
        # What was seen of the seed is no choice of anybody.
        {"repeats": False},
    ],
    ids=["processor", "another build", "repeats"],
)
def test_the_same_configuration_goes_on_in_another_session(
    record: Record, change: dict[str, Any]
) -> None:
    half = len(CASES) // 2
    first, rest = dict(list(every().items())[:half]), dict(list(every().items())[half:])
    record.add(first)
    record.add(rest, about(**change))
    found = record.page()
    [_, row] = found["Triagem"]
    assert row[:4] == ["`s`", "8", "8", "8"]
    # Only the times ask for the processor: the one of a machine does not hold for another.
    times = [row[2:4] for row in found["Tempo e memória por tarefa"][1:]]
    apart = [["A processor", "4"], ["Another processor", "4"]]
    assert times == (apart if "processor" in change else [["A processor", "8"]])


def test_two_digests_that_begin_alike_are_not_taken_for_one(record: Record) -> None:
    record.add(every(True), about(digest=BEGINS + "0" * 52))
    record.add(every(False), about(digest=BEGINS + "1" * 52))
    _, *rows = record.page()["Triagem"]
    # As many digits as it takes, and no more.
    assert [row[:4:3] for row in rows] == [[f"`s@{BEGINS}0`", "8"], [f"`s@{BEGINS}1`", "0"]]


def test_an_old_record_with_short_names_is_read_by_its_facts(record: Record) -> None:
    """There the name of a configuration had 12 digits of each hash. The facts have all of them."""
    cut, half = f"s@{BEGINS} observed {ONE[:12]}", len(CASES) // 2
    results = {case: task(place < half, 600) for place, case in enumerate(CASES)}
    for digit, cases in (("0", CASES[:half]), ("1", CASES[half:])):
        said = short(about(digest=BEGINS + digit * 52))
        record.add({case: results[case] for case in cases}, said, name=cut)
    _, *rows = record.page()["Triagem"]
    assert [row[:4] for row in rows] == [
        [f"`s@{BEGINS}0`", "4", "4", "4"],
        [f"`s@{BEGINS}1`", "4", "4", "0"],
    ]


def test_what_a_record_does_not_say_is_not_made_up(record: Record) -> None:
    said = about()
    del said["model"]["digest"]
    record.add(every(), said, name="s@abc observed c0ffee")
    record.add(every(False), about(digest=D))
    found = record.page()
    assert names(found["Triagem"][1:]) == ["`s`, digest desconhecido", "`s@dddddddddddd`"]
    evaluated = dict(found["O que foi avaliado"])
    name = evaluated["`s`, digest desconhecido, linha do produto"]
    assert name == f"`s@unknown observed window 8192 {ONE}`, com resultado: 8"


def test_only_cpu_and_only_gpu_are_separate_results(record: Record) -> None:
    """Who says which one it was is Ollama, by the part of the model in the memory of the card."""
    parts = {"só CPU": 0, "GPU": 100, "CPU e GPU": 40}
    for repetition, (_, video) in enumerate(parts.items(), 1):
        load = {"window": 8192, "bytes": 100, "video_bytes": video, "load_ms": 1.0}
        record.add(every(load=load), repetition=repetition)
    found = record.page()
    labels = [f"`s`, {part}" for part in parts]
    assert names(found["Linha de base do produto"][1:]) == labels
    where = [f"A processor, {part}" for part in parts]
    assert [row[2] for row in found["Tempo e memória por tarefa"][1:]] == where
    # With only one of them there is nothing to tell apart, but the times still say it.
    [_, only] = _only_cpu(record)["Tempo e memória por tarefa"]
    assert only[:3] == ["`s`", "produto", "A processor, só CPU"]


def _only_cpu(record: Record) -> Page:
    record.place.close()
    another = Record(record.place.folder.parent / "another")
    load = {"window": 8192, "bytes": 100, "video_bytes": 0, "load_ms": 1.0}
    another.add(every(load=load))
    try:
        return another.page()
    finally:
        another.place.close()


# ---------- the names in the record ----------


@pytest.fixture
def session(tmp_path: Path) -> Iterator[Session]:
    """What a session has once it is open, with no zone and no package."""
    origin = Origin(ONE, True, "0.1.0", "1.7", {}, "b" * 64)
    opened = Session(
        Setting(tmp_path / "eval", Product(tmp_path, origin), server(tmp_path / "simulated"))
    )
    with FakeOllama(lambda _: PLAIN, [FakeModel(MODEL)]) as ollama:
        opened.version = "0.40.25"
        opened.evaluation, opened.f0_passed = "e1", False
        opened.workplace = Workplace(tmp_path / "eval")
        opened.facts = Facts(Journal(tmp_path / "eval" / "facts.jsonl"))
        provider = Provider(ollama.address, simulated=True)
        about_it = {"provider": provider, "starts": 1, "ready": lambda: None, "ollama": ollama}
        opened.inference = SimpleNamespace(**about_it)  # type: ignore[assignment]
        yield opened
        opened.workplace.close()


def moves(session: Session, digest: str) -> None:
    """Somebody pulls the model again, and its name is now of another one."""
    ollama: FakeOllama = session.inference.ollama  # type: ignore[attr-defined]
    ollama.models[MODEL] = dataclasses.replace(ollama.models[MODEL], digest=digest)


@pytest.mark.parametrize("controlled", [False, True])
def test_no_two_configurations_have_the_same_name_in_the_record(
    session: Session, controlled: bool
) -> None:
    """The key of an execution has this name. With the same one, the second model would have the
    results of the first, and would never run."""
    found = []
    for digit in "01":
        moves(session, BEGINS + digit * 52)
        session._names.clear()  # as in another session
        found.append(session.configuration(MODEL, controlled))
    other = dataclasses.replace(session.setting.product.origin, commit=ONE[:12] + "9" * 28)
    product = dataclasses.replace(session.setting.product, origin=other)
    session.setting = dataclasses.replace(session.setting, product=product)
    session._names.clear()
    found.append(session.configuration(MODEL, controlled))
    assert len(set(found)) == len(session.configurations) == 3


def test_the_name_in_the_record_says_all_that_the_facts_do(session: Session) -> None:
    from docgen_eval.configurations import Identity

    for controlled in (False, True):
        name = session.configuration(MODEL, controlled)
        known = Identity.of(session.facts[str(session.configurations[name].facts)])
        assert Identity.read(name) == known
        assert name == whole(session.facts[str(session.configurations[name].facts)])
    # An old name does not say all of it, and nothing is made up from it.
    assert Identity.read(f"{MODEL}@{BEGINS} observed {ONE[:12]}") is None


def test_a_model_that_changed_under_its_name_has_no_result(
    session: Session, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Ollama loads a model by its name. If somebody pulls it again, the results of the new one
    would be in the record as if they were of the one before."""
    name = session.configuration(MODEL)
    keys = [Key("e1", "baseline", name, case, 1) for case in CASES[:3]]

    def trial(key: Key, _: Path, witness: Witness) -> Outcome:
        witness.load(8192)
        if key == keys[1]:
            moves(session, D)
        known = session.configurations[name].facts
        return Outcome("concluded", (), {**task(True, 60), "facts": known})

    monkeypatch.setattr(session, "_trial", lambda _: trial)
    ran = [(key, outcome.state) for key, outcome in session.run(keys)]
    # The third one does not begin until a person sees what happened.
    assert ran == [(keys[0], "concluded"), (keys[1], "invalid")]
    [attempt] = session.workplace.executions.attempts(keys[1])
    assert attempt.causes == ["model: its name is now of another one"]
    session._names.clear()
    assert session.configuration(MODEL) != name


def test_who_cannot_say_which_model_it_has_changes_no_result(
    session: Session, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Ollama may be the one that failed, and what that is was already said."""
    key = Key("e1", "baseline", session.configuration(MODEL), CASES[0], 1)
    failed = Outcome("interrupted", ("provider: cut",))

    def trial(*_: Any) -> Outcome:
        session.inference.ollama.models.clear()  # type: ignore[attr-defined]
        return failed

    monkeypatch.setattr(session, "_trial", lambda _: trial)
    [(_, outcome)] = [next(iter(session.run([key])))]
    assert (outcome.state, outcome.causes) == (failed.state, failed.causes)


def test_what_was_already_invalid_keeps_its_cause(
    session: Session, monkeypatch: pytest.MonkeyPatch
) -> None:
    key = Key("e1", "baseline", session.configuration(MODEL), CASES[0], 1)

    def trial(*_: Any) -> Outcome:
        moves(session, D)
        return Outcome("invalid", ("relay: another request",))

    monkeypatch.setattr(session, "_trial", lambda _: trial)
    [(_, outcome)] = session.run([key])
    assert outcome.causes == ("relay: another request", "model: its name is now of another one")


def test_an_evaluation_has_the_whole_hash_for_a_name() -> None:
    assert len(evaluation_id({"one": A}, A, {}, "0.40.25")) == 64


# ---------- who is who ----------


def test_the_page_says_all_that_there_is_of_each_configuration(record: Record) -> None:
    record.add(every(), about(digest=A))
    record.add(every(), about(digest=D, commit=OTHER))
    record.add(every(), about(digest=A, controlled=True, disabled=True), of="controlled")
    evaluated = dict(record.page()["O que foi avaliado"])
    one, other = "DocGen `111111111111`", "DocGen `222222222222`"
    said = {
        f"`s@aaaaaaaaaaaa`, {one}, linha do produto": about(digest=A),
        f"`s@dddddddddddd`, {other}, linha do produto": about(digest=D, commit=OTHER),
        f"`s@aaaaaaaaaaaa`, {one}, linha controlada": about(controlled=True, disabled=True),
    }
    for label, of in said.items():
        assert evaluated[label] == f"`{whole(of)}`, com resultado: 8"
    assert evaluated["DocGen"] == f"`{ONE}`, engine 0.1.0, `{OTHER}`, engine 0.1.0"


def test_two_versions_that_begin_alike_are_both_listed(record: Record) -> None:
    """An old record called both of them by the same name, and one hid the other."""
    commits = (ONE, ONE[:12] + "9" * 28)
    for repetition, commit in enumerate(commits, 1):
        record.add(every(), short(about(commit=commit)), repetition=repetition)
    found = record.page()
    listed = dict(found["O que foi avaliado"])["DocGen"]
    assert listed == ", ".join(f"`{commit}`, engine 0.1.0" for commit in commits)
    # Nor is one the second repetition of the other.
    rows = found["Linha de base do produto"][1:]
    assert [row[:3] for row in rows] == [[f"`s`, DocGen `{commits[1][:13]}`", "8", "8"]]


def test_what_has_no_result_says_of_which_configuration_it_is(record: Record) -> None:
    for digest, times in ((A, 1), (D, 2)):
        said = about(digest=digest)
        record.add({CASES[0]: task(True, 600)}, said)
        for case in CASES[1 : times + 1]:
            # It was cut before anything was known of it, and the record has its name.
            lost = iter([Outcome("interrupted", ("provider: cut",))])
            key = Key("e1", "baseline", whole(said), case, 1)
            next(record.place.run([key], lambda *_, lost=lost: next(lost)))
    said = about("big")
    key = Key("e1", "baseline", whole(said), CASES[0], 1)
    next(record.place.run([key], lambda *_: Outcome("interrupted", ("zone: broken",))))
    _, *rows = record.page()["Sem resultado"]
    assert rows == [
        ["`s@aaaaaaaaaaaa`", "interrompida", "provider: cut", "1"],
        ["`s@dddddddddddd`", "interrompida", "provider: cut", "2"],
        # Nothing of this one ended, and its name says all that there is to know of it.
        ["`big`", "interrompida", "zone: broken", "1"],
    ]
    old = Key("e1", "baseline", "big@0123456789ab observed c0ffee", CASES[0], 1)
    next(record.place.run([old], lambda *_: Outcome("interrupted", ("zone: broken",))))
    row = record.page()["Sem resultado"][-1]
    assert row[0] == "`big@0123456789ab observed c0ffee`"


def test_facts_with_the_name_of_others_are_refused(tmp_path: Path) -> None:
    journal = Journal(tmp_path / "facts.jsonl")
    journal.append({"id": "one", "facts": about()})
    journal.append({"id": "one", "facts": about()})
    assert Facts(Journal(tmp_path / "facts.jsonl"))["one"] == about()
    journal.append({"id": "one", "facts": about(digest=D)})
    with pytest.raises(JournalError, match="the same name"):
        Facts(Journal(tmp_path / "facts.jsonl"))


def test_the_facts_have_a_name_with_the_whole_hash(tmp_path: Path) -> None:
    assert len(Facts(Journal(tmp_path / "facts.jsonl")).add(about())) == 64


def test_a_result_without_its_facts_is_no_result_of_anybody(record: Record) -> None:
    record.add(every())
    record.known = Facts(Journal(record.place.folder / "another.jsonl"))
    with pytest.raises(JournalError, match="facts"):
        record.page()


# ---------- what is compared ----------


def test_only_one_thing_changes_between_two_that_are_compared(record: Record) -> None:
    """Another model with the same DocGen (8.4), or another DocGen with the same model (7.5)."""
    record.add(every(True), about("s", commit=ONE))
    record.add(every(False), about("t", commit=ONE))
    record.add(every(False), about("s", commit=OTHER))
    _, *rows, note = record.page()["Comparações"]
    one, other = "DocGen `111111111111`", "DocGen `222222222222`"
    assert [row[:4] for row in rows] == [
        [f"`s`, {one} → `t`, {one}", "-100 pontos", "0", "8"],
        [f"`s`, {one} → `s`, {other}", "-100 pontos", "0", "8"],
    ]
    assert note[0].startswith("Uma diferença que não aparece não prova")


def test_the_two_lines_are_compared_for_the_same_model_and_docgen(record: Record) -> None:
    """What the four changes of the controlled line do together (plan, 7.2)."""
    wrong = every() | {case: task(False, 600) for case in CASES[:2]}
    record.add(wrong, about(digest=A))
    record.add(every(), about(digest=A), repetition=2)
    record.add(every(), about(digest=A, controlled=True, disabled=True), of="controlled")
    # Its product line was with another digest, so there is nothing to compare it with.
    record.add(every(False), about("t", digest=A))
    record.add(every(), about("t", digest=D, controlled=True, disabled=True), of="controlled")
    found = record.page()
    _, row, *notes = found["Linha do produto e linha controlada"]
    assert row == ["`s`", "+12 pontos", "2", "0", "6", "0,50"]
    assert "quatro mudanças juntas" in notes[0][0]
    assert "`t@dddddddddddd`" in notes[1][0]
    # A comparison puts nothing together: each line has its own rate.
    assert found["Linha de base do produto"][1][:4] == ["`s`", "8", "16", "14"]
    assert [row[:4] for row in found["Linha de base controlada"][1:]] == [
        ["`s`", "8", "8", "8"],
        ["`t@dddddddddddd`", "8", "8", "8"],
    ]
    head, *_ = found["Certas em cada caso"]
    assert head[1:] == [
        *("`s`", "`t@aaaaaaaaaaaa`"),
        *("`s`, controlada", "`t@dddddddddddd`, controlada"),
    ]


# ---------- the phases and the reference ----------


def phases(
    record: Record,
    of: Callable[[str, bool], dict[str, Any]],
    right: Callable[[str], bool] = lambda _: True,
    until: str = "F4",
) -> None:
    """Runs the phases as a session does, with what each model is there."""
    lines: dict[str, str] = {}

    def name(model: str, controlled: bool) -> str:
        said = of(model, controlled)
        lines[whole(said)] = record.known.add(said)
        return whole(said)

    def execute(key: Key, _: Path) -> Outcome:
        if key.case in STEPS:
            end = step(key.case, True)
        else:
            end = task(right(key.configuration.partition("@")[0]), 600)
        about_it = {"facts": lines[key.configuration], "firstRequest": "same", **CONFIRMED}
        return Outcome("concluded", (), {**end, **about_it})

    plan = Phases("e1", record.place.executions, FROZEN, tuple(STEPS), CANDIDATES, name)
    for phase in PHASES[: PHASES.index(until) + 1]:  # type: ignore[arg-type]
        list(plan.run(phase, lambda keys: record.place.run(keys, execute)))


def test_the_reference_is_a_configuration_and_not_a_name(record: Record) -> None:
    phases(record, lambda model, controlled: about(model, controlled=controlled))
    text = record.page()["Fases"]
    assert ["F3", "16 de 16", "0"] in [row[:3] for row in text]
    assert text[-1] == ["Modelo de referência: `s`."]


def test_no_phase_is_counted_with_a_model_that_may_be_two(record: Record) -> None:
    """The tag moved, and the model of the first session is not the one of the second."""
    phases(record, lambda model, controlled: about(model, controlled=controlled), until="F2")
    record.add(every(False), about(digest=D))
    found = record.page()
    [[said]] = found["Fases"]
    assert "`s@aaaaaaaaaaaa`; `s@dddddddddddd`" in said
    assert "--configuration" in said
    assert "Modelo de referência" not in str(found)
    # Everything that does not have to choose is there, with each one apart.
    assert [row[:4] for row in found["Triagem"][1:] if row[0].startswith("`s")] == [
        ["`s@aaaaaaaaaaaa`", "8", "8", "8"],
        ["`s@dddddddddddd`", "8", "8", "0"],
    ]


@pytest.mark.parametrize(
    ("chosen", "reference"),
    [([f"s@{A[:12]}"], "`s@aaaaaaaaaaaa`"), ([f"s@{D[:12]}"], "`t`")],
    ids=["the first", "the last"],
)
def test_a_person_says_which_one_the_phases_are_of(
    record: Record, chosen: list[str], reference: str
) -> None:
    phases(record, lambda model, controlled: about(model, controlled=controlled), until="F2")
    record.add(every(False), about(digest=D))
    text = record.page(chosen)["Fases"]
    assert [row[:3] for row in text[1:4]] == [
        ["F1", "6 de 6", "0"],
        ["F2", "12 de 12", "0"],
        ["F3", "0 de 16", "16"],
    ]
    assert text[-1] == [f"Modelo de referência: {reference}."]


def test_who_is_chosen_has_to_be_there_and_be_one(record: Record) -> None:
    record.add(every(), about(digest=BEGINS + "0" * 52))
    record.add(every(), about(digest=BEGINS + "1" * 52))
    [[said]] = record.page([f"s@{BEGINS}"])["Fases"]
    assert f"`s@{BEGINS}0`; `s@{BEGINS}1`" in said
    with pytest.raises(EvaluationError, match="no configuration"):
        record.page(["s@fff"])


def test_the_lines_of_the_reference_are_of_the_same_model(record: Record) -> None:
    """F3 was with one digest and F4 with another: neither of the two has the whole evaluation."""
    phases(record, lambda model, controlled: about(model, digest=D if controlled else A))
    [[said]] = record.page()["Fases"]
    assert "`s@aaaaaaaaaaaa`; `s@dddddddddddd`" in said


def test_each_docgen_has_its_own_phases(record: Record) -> None:
    """The same models with two versions of the product are not twice the same phase."""
    for commit, best, until in ((ONE, "s", "F4"), (OTHER, "t", "F2")):
        phases(
            record,
            lambda model, controlled, commit=commit: about(
                model, controlled=controlled, commit=commit
            ),
            lambda model, best=best: model == best,
            until,
        )
    found = record.page()
    text = found["Fases"]
    rows = [row[:3] for row in text if row[0] in PHASES]
    assert rows == [
        *(["F1", "6 de 6", "0"], ["F2", "12 de 12", "0"]),
        *(["F3", "16 de 16", "0"], ["F4", "50 de 50", "0"]),
        *(["F1", "6 de 6", "0"], ["F2", "12 de 12", "0"]),
        *(["F3", "0 de 16", "16"], ["F4", "0 de 50", "50"]),
    ]
    one, other = "DocGen `111111111111`", "DocGen `222222222222`"
    alone = [row[0] for row in text if len(row) == 1]
    assert [f"{one}:", f"{other}:"] == [line for line in alone if line.startswith("DocGen")]
    assert [f"Modelo de referência: `s`, {one}.", f"Modelo de referência: `t`, {other}."] == [
        line for line in alone if line.startswith("Modelo")
    ]
    # The whole page is there, and only the first one went on to the steps.
    assert found.keys() >= {
        *("Triagem", "Linha de base do produto", "Linha de base controlada", "Comparações"),
        *("Certas em cada caso", "Mapa das falhas", "Agentes nas tarefas", "Fora do escopo"),
        *("Casos de um passo, linha controlada", "Parâmetros", "Tempo e memória por tarefa"),
    }
    assert set(names(found["Casos de um passo, linha controlada"][1:])) == {f"`s`, {one}"}
    assert [row[:4] for row in found["Linha de base do produto"][1:]] == [
        [f"`s`, {one}", "8", "24", "24"]
    ]


# ---------- F0 ----------


def test_the_record_of_f0_in_the_repository_is_shown_whole() -> None:
    executions = Executions(Journal(f0.RECORD / f0.EXECUTIONS))
    [evaluation] = {key.evaluation for key in executions.concluded()}
    known = Facts(Journal(f0.RECORD / "facts.jsonl"))
    found = sections(Report(executions, known, evaluation, FROZEN, CANDIDATES).page())
    head, *rows = found["F0, com o provedor simulado"]
    models = ["`simulated:100`", "`simulated:0`"]
    assert head == ["Tarefa", *models, "Primeiro pedido"]
    assert len(rows) == 12 + 1 + 6
    assert {row[-1] for row in rows[:12]} == {"igual"}
    assert rows[12] == ["Casos de um passo", *models]
    assert [row[1] for row in rows[13:]] == [
        *("8 de 8 aceitos", "8 de 8 aceitos", "12 de 12 aceitos", "6 de 6 aceitos"),
        *("4 de 4 aceitos", "4 à espera de uma pessoa"),
    ]
    evaluated = dict(found["O que foi avaliado"])
    assert evaluated["Execuções com resultado"] == "108"


def test_the_first_request_is_compared_with_the_same_docgen(record: Record) -> None:
    """Another version may ask for it with other words, and that is no defect of the evaluator."""
    for commit in (ONE, OTHER):
        for model in ("simulated:100", "simulated:0"):
            said = about(model, commit=commit)
            line = {"facts": record.known.add(said), "firstRequest": f"of {commit}"}
            end = Outcome("concluded", (), {**task(True, 60), **line, **CONFIRMED})
            key = Key("e1", "smoke", whole(said), CASES[0], 1)
            list(record.place.run([key], lambda *_, end=end: end))
    text = record.page()["F0, com o provedor simulado"]
    tasks = [row for row in text if row[0] == f"`{CASES[0]}`"]
    assert tasks == [[f"`{CASES[0]}`", "certa", "certa", "igual"]] * 2
    heads = [row for row in text if row[0] == "Tarefa"]
    assert [head[1].partition(", ")[2] for head in heads] == [
        *("DocGen `111111111111`", "DocGen `222222222222`"),
    ]


def test_a_first_request_alone_was_not_compared(record: Record) -> None:
    """The half of F0 with one DocGen and the half with another say nothing of each other."""
    for model, commit in (("simulated:100", ONE), ("simulated:0", OTHER)):
        said = about(model, commit=commit)
        line = {"facts": record.known.add(said), "firstRequest": "the same"}
        end = Outcome("concluded", (), {**task(True, 60), **line, **CONFIRMED})
        key = Key("e1", "smoke", whole(said), CASES[0], 1)
        list(record.place.run([key], lambda *_, end=end: end))
    text = record.page()["F0, com o provedor simulado"]
    assert [row for row in text if row[0] == f"`{CASES[0]}`"] == [
        [f"`{CASES[0]}`", "certa", "—"]
    ] * 2
