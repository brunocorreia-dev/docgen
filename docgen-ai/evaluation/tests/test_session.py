"""A whole session, with the simulated provider and the packaged DocGen (plan, 5.3, 6.4 and 10)."""

import dataclasses
import json
import shutil
import socket
from collections import Counter
from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path
from typing import Any

import pytest
from docgen_eval import environment, f0
from docgen_eval.case import TASKS, Case, load_all
from docgen_eval.evaluation import Executions, Exposure, Key, Outcome
from docgen_eval.execution import PROGRAMS_OF_CASES
from docgen_eval.frozen import FrozenError, close
from docgen_eval.journal import Journal
from docgen_eval.phases import Candidates, PhaseError
from docgen_eval.product import Product
from docgen_eval.publishing import EXECUTIONS, FACTS
from docgen_eval.report import Report
from docgen_eval.session import LAST_PHASE, Session, SessionError, Setting
from docgen_eval.simulated import PREFIX, server
from docgen_eval.steps import load_steps

pytestmark = pytest.mark.zones

TASK = "py-validation"
STEPS = (
    *("planner-java-bug", "executor-py-validation", "reviewer-java-bug-defect"),
    *("debugger-js-large", "documenter-py-timeout", "memory-js-large"),
)
ASKED = (TASK, *STEPS)
PLANTED = "planted-7d1f4c0a5b"


@dataclass(frozen=True)
class Ran:
    setting: Setting
    evaluation: str
    outcomes: Mapping[Key, Outcome]
    tried: Mapping[str, f0.Tried]


@pytest.fixture(scope="module")
def setting(product: Product, tmp_path_factory: pytest.TempPathFactory) -> Setting:
    folder = tmp_path_factory.mktemp("session")
    cases = load_all()
    close(cases, load_steps(cases)).write(folder / "frozen.json")
    return Setting(
        folder=folder / "eval",
        product=product,
        server=server(folder / "simulated"),
        frozen=folder / "frozen.json",
    )


@pytest.fixture(scope="module")
def ran(setting: Setting) -> Ran:
    """One task and one step of each agent, with a model that knows them and with one that does
    not. The evaluator has a secret of its own meanwhile."""
    with pytest.MonkeyPatch.context() as patch, Session(setting) as session:
        patch.setenv("A_TOKEN_OF_THE_MACHINE", PLANTED)
        outcomes = dict(session.run(f0.keys(session, ASKED)))
        executions = session.workplace.executions
        found = f0.tried(executions, session.evaluation, ASKED, session.steps)
        tried = {one.case: one for one in found}
        return Ran(setting, session.evaluation, outcomes, tried)


def test_who_knows_is_right_and_who_does_not_is_wrong(ran: Ran) -> None:
    assert {outcome.state for outcome in ran.outcomes.values()} == {"concluded"}
    assert {name: one.problems for name, one in ran.tried.items()} == dict.fromkeys(ASKED, ())


def test_each_result_says_what_it_was_made_with(ran: Ran) -> None:
    facts = {line["id"]: line["facts"] for line in Journal(ran.setting.folder / FACTS)}
    ends = [outcome.result for outcome in ran.outcomes.values()]
    assert {end["facts"] for end in ends} == facts.keys()
    for about in facts.values():
        assert about["provider"]["simulated"]
        assert about["product"]["commit"] == ran.setting.product.origin.commit
        assert about["inference"]["contextWindowAsked"] == 8192
        assert about["machine"]["programs"].keys() == set(PROGRAMS_OF_CASES)
    assert all(end["memory"]["ollama"] > 0 for end in ends)
    assert {end["ollamaStarts"] for end in ends} == {1}
    assert all(end["window"] == end["load"]["window"] == 8192 for end in ends)
    # A step says the case that it was taken from, which the list may reserve some day.
    sources = {key.case: outcome.result.get("source") for key, outcome in ran.outcomes.items()}
    steps = load_steps(load_all())
    assert sources == {TASK: None, **{name: steps[name].case.id for name in STEPS}}


def test_what_a_model_will_have_is_written_before_it_has_it(ran: Ran) -> None:
    """In the line of the beginning, and the end says nothing else (plan, 5.3)."""
    cases = load_all()
    shown = {TASK: cases[TASK], **{name: load_steps(cases)[name].case for name in STEPS}}
    executions = Executions(Journal(ran.setting.folder / EXECUTIONS))
    attempts = dict(executions.all())
    assert attempts.keys() == ran.outcomes.keys()
    for key, attempt in attempts.items():
        case, facts = shown[key.case], attempt.end["facts"]
        assert attempt.exposure == Exposure(facts, True, case.id, case.asked_sha256)
        assert "shown" not in attempt.end


def test_each_result_says_that_its_model_was_the_one_who_answered(ran: Ran) -> None:
    """With the server that Ollama is replaced by, as it runs in its zone (plan, 6.4)."""
    facts = {line["id"]: line["facts"] for line in Journal(ran.setting.folder / FACTS)}
    for _, attempt in Executions(Journal(ran.setting.folder / EXECUTIONS)).all():
        digest = facts[attempt.end["facts"]]["model"]["digest"]
        identity = {**attempt.end["identity"]}
        assert identity.pop("seconds") < 10
        assert identity.pop("last") <= attempt.end["at"]
        times = len(attempt.end["calls"]) + 3
        assert identity == {
            **{"expected": digest, "loaded": digest, "state": "same", "restarted": False},
            **{"looks": times, "confirmed": times, "doubts": []},
        }


def test_no_secret_of_the_machine_is_kept(ran: Ran) -> None:
    """A planted token, in a whole execution (plan, 10.7, item 15)."""
    kept = [path for path in ran.setting.folder.rglob("*") if path.is_file()]
    assert len(kept) > 100
    assert not [path for path in kept if PLANTED.encode() in path.read_bytes()]
    # Neither the token of the server of DocGen, which was in its folder while it ran.
    assert not [path for path in kept if path.name == "server.json"]
    for name in (EXECUTIONS, FACTS):
        text = (ran.setting.folder / name).read_text(encoding="utf-8")
        for private in (str(ran.setting.folder), str(Path.home()), socket.gethostname()):
            assert private not in text


def test_no_real_model_runs_before_f0(
    ran: Ran, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The one of this same evaluator, with every case (plan, 11.4)."""
    asked = []

    def passed(evaluation: str, cases: Any, steps: Any) -> bool:
        asked.append((evaluation, len(cases), len(steps)))
        return False

    monkeypatch.setattr(f0, "passed", passed)
    server = dataclasses.replace(ran.setting.server, simulated=False)
    setting = dataclasses.replace(ran.setting, folder=tmp_path / "eval", server=server)
    with Session(setting) as real:
        assert asked == [(ran.evaluation, 12, 42)]
        assert real.evaluation != ran.evaluation
        key = Key(real.evaluation, "baseline", "a model", TASK, 1)
        with pytest.raises(FrozenError, match="F0 has to pass before a real model"):
            next(real.run([key]))
        assert not (setting.folder / EXECUTIONS).exists()


def test_a_computer_without_room_for_any_small_model_has_its_page(ran: Ran, tmp_path: Path) -> None:
    """F1 ends, what needs a reference does not begin, and the page says why (plan, 11.3)."""
    candidates = Candidates(small=(f"{PREFIX}huge",), medium=(f"{PREFIX}100",))
    with Session(dataclasses.replace(ran.setting, folder=tmp_path / "eval")) as session:
        plan = session.phases(candidates)
        states = Counter(outcome.state for _, outcome in plan.run("F1", session.run))
        # The model that does not fit is tried twice in each case before that is a result.
        assert states == {"concluded": 4, "interrupted": 2}
        assert list(plan.run("F2", session.run)) == []
        for phase in ("F3", "F4"):
            with pytest.raises(PhaseError, match="no small model finishes a task"):
                next(plan.run(phase, session.run))
        executions = session.workplace.executions
        # A model that never loads has nothing of the case, and only then does the record say so.
        said = [
            (f"{PREFIX}huge" in k.configuration, a.end.get("shown")) for k, a in executions.all()
        ]
        assert Counter(said) == {(True, False): 4, (False, None): 2}
        page = Report(
            *(executions, session.facts, session.evaluation, session.frozen, candidates)
        ).page()
    assert "| F1 | 4 de 4 | 0 |" in page
    assert "| F3 | não se aplica | — |" in page
    assert "Modelo de referência: **nenhum**." in page
    assert f"| `{PREFIX}huge` | pequeno | 2 de 2 | 0 | não termina neste hardware: falta" in page
    assert f"| `{PREFIX}100` | médio | 2 de 2 | 2 | terminou a F1 |" in page


@pytest.fixture(scope="module")
def another(ran: Ran) -> Any:
    """Another session in the same folder, after the first one closed."""
    with Session(ran.setting) as session:
        yield session


def test_the_next_session_goes_on_from_there(ran: Ran, another: Session) -> None:
    assert another.evaluation == ran.evaluation
    keys = f0.keys(another, ASKED)
    assert set(keys) == ran.outcomes.keys()
    assert list(another.run(keys)) == []
    # The memory that was free is of each session. The rest is what the first one wrote down.
    facts = [line["facts"] for line in Journal(ran.setting.folder / FACTS)]
    for about in facts:
        del about["machine"]["availableBytes"]
    assert facts[2:] == facts[:2]


def test_a_reserved_case_waits_for_the_last_phase(
    another: Session, monkeypatch: pytest.MonkeyPatch
) -> None:
    """With a real model. What the simulated one does with it says nothing (plan, 5.3)."""
    kept, *_ = another.frozen.reserved
    name = another.configuration(f0.KNOWS)
    asked = [Key(another.evaluation, "smoke", name, case, 9) for case in (kept, TASK)]
    assert another.refused(asked) == []
    monkeypatch.setattr(
        another.inference, "provider", dataclasses.replace(another.provider, simulated=False)
    )
    before = (another.setting.folder / EXECUTIONS).read_bytes()
    for refused in ("smoke", "baseline", "controlled", "experiment", "final"):
        keys = [dataclasses.replace(key, set=refused) for key in asked]
        with pytest.raises(FrozenError, match="only runs with a real model in the last phase"):
            next(another.run(keys))
    assert another.refused(asked[1:]) == []
    assert another.refused([dataclasses.replace(asked[0], set=LAST_PHASE)]) == []
    # A step that was taken from it is the same thing.
    step = dataclasses.replace(another.steps[STEPS[0]], case=another.cases[kept])
    monkeypatch.setitem(another.steps, step.id, step)
    with pytest.raises(FrozenError, match="only runs with a real model in the last phase"):
        next(another.run([dataclasses.replace(asked[1], set="controlled", case=step.id)]))
    # Not even the case that could run began, nor does the message say which one is kept.
    assert (another.setting.folder / EXECUTIONS).read_bytes() == before
    assert kept not in str(another.refused(asked))


def test_a_repository_of_somebody_else_does_not_run(another: Session) -> None:
    name = another.configuration(f0.KNOWS)
    key = Key(another.evaluation, "smoke", name, "of-somebody-else", 1)
    with pytest.raises(FrozenError, match="of-somebody-else: not a case of the evaluator"):
        next(another.run([key]))


def test_after_a_check_was_corrected_every_execution_is_judged_again(
    ran: Ran, another: Session, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The step that the same checks decide too (plan, 10.3)."""
    copy = shutil.copytree(TASKS / TASK, tmp_path / TASK)
    text = (copy / "case.toml").read_text(encoding="utf-8")
    before, _, checks = text.partition("[[checks]]")
    line = next(line for line in checks.splitlines() if line.startswith("expected = "))
    wrong = checks.replace(line, "expected = '\"what nobody returns\"'", 1)
    (copy / "case.toml").write_text(f"{before}[[checks]]{wrong}", encoding="utf-8")
    corrected = Case.load(copy)
    monkeypatch.setitem(another.cases, TASK, corrected)
    monkeypatch.setattr(another, "steps", load_steps(another.cases))

    concerned = {key for key in ran.outcomes if key.case in (TASK, "executor-py-validation")}
    # An evaluator was killed while it did the same: in the middle of one, and after another.
    middle, after, *_ = sorted(concerned, key=str)
    for key, left in ((middle, "place/area"), (after, "judgement.json")):
        name = f"judgement-{corrected.sha256[:12]}/{left}"
        (another.workplace.place(key, 1) / name).mkdir(parents=True)
    lines = len(list(Journal(ran.setting.folder / EXECUTIONS)))
    assert set(another.judge_again(TASK, "a check was not right")) == concerned
    for key in concerned:
        result = another.workplace.executions.result(key)
        assert result is not None
        assert result["judgement"]["case"] == corrected.sha256
        assert not result["judgement"]["right"]
        assert not result["success"]
    record = list(Journal(ran.setting.folder / EXECUTIONS))
    assert [line["event"] for line in record[lines:]] == ["judge"] * 4
    # What was said before is still there.
    first = {json.dumps(o.result["judgement"]) for k, o in ran.outcomes.items() if k in concerned}
    kept = {json.dumps(line["judgement"]) for line in record[:lines] if "judgement" in line}
    assert first <= kept
    assert another.judge_again(TASK, "nothing changed since") == []

    shutil.rmtree(another.workplace.place(next(iter(concerned)), 1) / "tree")
    monkeypatch.setitem(another.cases, TASK, load_all()[TASK])
    with pytest.raises(SessionError, match="what these executions left is not here"):
        another.judge_again(TASK, "the first one was right")


def test_a_list_that_does_not_match_is_refused(setting: Setting, tmp_path: Path) -> None:
    about = json.loads(setting.frozen.read_text(encoding="utf-8"))
    about["cases"][TASK]["sha256"] = "0" * 64
    (tmp_path / "frozen.json").write_text(json.dumps(about), encoding="utf-8")
    with (
        pytest.raises(SessionError, match=f"{TASK}: not the case that was closed"),
        Session(dataclasses.replace(setting, frozen=tmp_path / "frozen.json")),
    ):
        pass


@pytest.mark.parametrize("zone", ["product", "judge", "inference"])
def test_a_session_does_not_begin_with_a_zone_that_is_not_right(
    setting: Setting, tmp_path: Path, monkeypatch: pytest.MonkeyPatch, zone: str
) -> None:
    def found(spec: Any, *_: Any) -> list[str]:
        return ["it reaches the network"] if spec.name.startswith(zone) else []

    monkeypatch.setattr(environment, "defects", found)
    monkeypatch.setattr("docgen_eval.inference.defects", found)
    elsewhere = dataclasses.replace(setting, folder=tmp_path / "eval")
    with (
        pytest.raises(SessionError, match=f"^{zone} zone: it reaches the network$"),
        Session(elsewhere),
    ):
        pass
    assert not (elsewhere.folder / EXECUTIONS).exists()
    assert not (elsewhere.folder / "session").exists()
