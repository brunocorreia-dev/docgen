"""The commands of the evaluator. Each one says what it needs with ``--help``.

    sudo ../.venv/bin/python -m docgen_eval --simulated f0
    sudo ../.venv/bin/python -m docgen_eval --ollama DIR --models DIR run F1

It has to be root, to make the zones. Nothing inside them runs as root.
"""

import argparse
import contextlib
import os
import shutil
import sys
import tempfile
import time
from collections.abc import Iterable, Iterator, Mapping, Sequence
from pathlib import Path

from docgen_eval import f0
from docgen_eval.case import Case, CaseError, load_all
from docgen_eval.evaluation import (
    EvaluationError,
    Executions,
    Key,
    Outcome,
    Workplace,
    lock,
    recorded,
)
from docgen_eval.execution import PROGRAMS_OF_CASES
from docgen_eval.facts import Facts
from docgen_eval.frozen import FROZEN, Frozen, FrozenError, close, summary
from docgen_eval.inference import Server, installed
from docgen_eval.journal import Journal, JournalError, private_folder
from docgen_eval.judge import Judge
from docgen_eval.phases import NOBODY, PHASES, Candidates, PhaseError
from docgen_eval.product import Product, ProductError
from docgen_eval.provider import NotLoadedError, ProviderError, RemoteModelError
from docgen_eval.publishing import (
    CHECKOUT,
    EXECUTIONS,
    FACTS,
    RESULTS,
    PublishingError,
    go_on,
    pack,
    publish,
)
from docgen_eval.recording import Engine, RecordingError, record_steps
from docgen_eval.report import Report
from docgen_eval.session import Session, SessionError, Setting
from docgen_eval.simulated import server
from docgen_eval.steps import load_steps
from docgen_eval.validation import validate
from docgen_eval.zone import Machine, ZoneError, is_personal, own_mounts

FOLDER = Path("/var/tmp/docgen-eval")  # noqa: S108 - it is made for root alone
SIMULATED = Candidates(
    small=("simulated:80", "simulated:60", "simulated:40"),
    medium=("simulated:0", "simulated:huge"),
)
"""For a rehearsal of the phases. It says nothing of any model."""
STOPS = (
    *(CaseError, EvaluationError, FrozenError, JournalError, NotLoadedError, PhaseError),
    *(ProductError, ProviderError, PublishingError, RecordingError, RemoteModelError),
    *(SessionError, ZoneError),
)
"""What a person has to look at. Anything else is a defect of the evaluator."""


class Commands:
    def __init__(self, options: argparse.Namespace) -> None:
        self.options = options
        self.folder = folder_of(options)
        if is_personal(self.folder):
            raise SessionError("the folder of the evaluator cannot be inside a personal one")
        private_folder(self.folder)
        self._began = time.monotonic()

    def say(self, text: str) -> None:
        print(f"{time.monotonic() - self._began:7.1f}s  {text}", flush=True)

    # ---------- the cases ----------

    def validate(self) -> int:
        """The hidden checks of each case, against its three versions (5.2)."""
        cases = load_all()
        return min(self._not_valid(_known(self.options.cases, cases), cases), 1)

    def _not_valid(self, names: Iterable[str], cases: Mapping[str, Case]) -> int:
        judge, wrong = Judge(Machine.with_programs(PROGRAMS_OF_CASES)), 0
        with self._scratch() as place:
            for name in names:
                problems = validate(cases[name], judge, place / name).problems
                self.say(f"{name}: {'; '.join(problems) or 'valid'}")
                wrong += bool(problems)
        return wrong

    def _require_valid(self, names: Iterable[str], cases: Mapping[str, Case]) -> None:
        if self._not_valid(names, cases):
            raise SessionError("a case that is not valid measures nothing")

    def draw(self) -> int:
        """Chooses the reserved cases and closes the list with the hash of every case (5.3)."""
        folders = {self.folder.resolve()}
        if FOLDER.exists():
            # Wherever this one works, the list is the same for the real models that ran there.
            folders.add(FOLDER.resolve())
        with contextlib.ExitStack() as stack:
            for folder in folders:
                # An evaluator at work may show a case at any moment, by the list that it has read.
                stack.enter_context(lock(folder))
            if RESULTS.exists():
                raise FrozenError("there are results already: the list does not change any more")
            for folder in folders:
                facts = Facts(Journal(folder / FACTS))
                if had := list(facts.of_real_models(recorded(folder))):
                    raise FrozenError(
                        "there are results already, or attempts that may have shown a case to a "
                        f"real model ({facts.explained(had)}): the list does not change any more"
                    )
            if FROZEN.exists() and not self.options.again:
                raise FrozenError("the list is closed: --again makes another draw")
            cases = load_all()
            frozen = close(cases, load_steps(cases), self.options.seed)
            frozen.write(FROZEN)
        self.say(f"{len(frozen.steps)} steps, {summary(frozen)}")
        return 0

    def record(self) -> int:
        """What DocGen asks of the agents in the cases of a step (section 4)."""
        steps = load_steps(load_all(), recorded=False)
        wanted = [steps[name] for name in _known(self.options.steps, steps)]
        with lock(self.folder):
            product = self._product()
        with self._scratch() as place:
            engine = Engine.of(CHECKOUT, place / "engine")
            record_steps(wanted, product, engine, place / "tasks", watch=self.say)
        return 0

    # ---------- a session ----------

    def _product(self) -> Product:
        products = self.folder / "products"
        products.mkdir(exist_ok=True)
        if self.options.packaged:
            return Product.add(products, CHECKOUT)
        self.say(f"the package of {self.options.commit}")
        return Product.of(products, CHECKOUT, self.options.commit)

    @contextlib.contextmanager
    def _scratch(self) -> Iterator[Path]:
        """A new folder, for what is not kept."""
        folder = Path(tempfile.mkdtemp(prefix="scratch-", dir=self.folder))
        try:
            yield folder
        finally:
            shutil.rmtree(folder, ignore_errors=True)

    def _server(self) -> Server:
        if self.options.simulated:
            return server(self.folder / "simulated")
        if not (self.options.ollama and self.options.models):
            raise SessionError("say which provider: --simulated, or --ollama and --models")
        return installed(self.options.ollama.resolve(), self.options.models.resolve())

    def _session(self) -> Session:
        # The session has the lock only later. Until then, what is half made here looks to another
        # evaluator like what a killed one left.
        with lock(self.folder):
            provider = self._server()
            if not self.options.simulated and go_on(self.folder):
                self.say("goes on from the published records")
            product = self._product()
        session = Session(Setting(self.folder, product, provider))
        self.say("checks the zones")
        return session

    def _run(self, runs: Iterable[tuple[Key, Outcome]]) -> None:
        for key, outcome in runs:
            result, model = outcome.result, key.configuration.partition("@")[0]
            ended = result.get("situation") or {True: "right", False: "wrong"}.get(
                result.get("success", ""), "waits for a person"
            )
            why = "; ".join(outcome.causes)
            self.say(f"{key.case} {model} #{key.repetition}: {why or ended}")

    def check(self) -> int:
        """Every property of the three zones (10.2), the list of the cases and the product."""
        with self._session() as session:
            self.say(f"evaluation {session.evaluation}, Ollama {session.version}: ready")
        return 0

    def f0(self) -> int:
        """The checks of every case, and then every case with a model that knows the answer and
        with one that makes the mistake (5.2)."""
        if not self.options.simulated:
            raise SessionError("F0 is only for the simulated provider")
        cases = load_all()
        names = _known(self.options.cases, {**cases, **load_steps(cases)})
        self._require_valid([name for name in names if name in cases], cases)
        with self._session() as session:
            self._run(session.run(f0.keys(session, names)))
            executions = session.workplace.executions
            pair = session.configuration(f0.KNOWS), session.configuration(f0.MISTAKES)
            tried = f0.tried(executions, session.evaluation, names, session.steps, pair)
        wrong = [one for one in tried if one.problems]
        for one in wrong:
            self.say(f"{one.case}: {'; '.join(one.problems)}")
        self.say(f"{len(tried) - len(wrong)} of {len(tried)} cases as they should be")
        return min(len(wrong), 1)

    def run(self) -> int:
        """A phase, from where it was (11.2)."""
        candidates = SIMULATED if self.options.simulated else Candidates.load()
        with self._session() as session:
            phases = session.phases(candidates)
            self._run(phases.run(self.options.phase, session.run))
            keys = phases.keys(self.options.phase)
            left = len(keys) - len(phases.ends(keys))
        what = f"ended, with {left} executions without a result"
        self.say(f"{self.options.phase} {what if keys else f'has nothing to run: {NOBODY}'}")
        return 0

    def judge(self) -> int:
        """All the executions of a case again, after its checks were corrected (10.3). The new
        ones are validated before, as the others were."""
        cases, reason = load_all(), self.options.reason
        [name] = _known([self.options.case], cases)
        self._require_valid([name], cases)
        frozen, case = Frozen.load(FROZEN), cases[name]
        if frozen.cases[name].sha256 != case.sha256:
            corrected = frozen.correct(case, reason)
            if problems := corrected.problems(cases, load_steps(cases)):
                raise FrozenError("; ".join(problems))
            corrected.write(FROZEN)
        with self._session() as session:
            for key in session.judge_again(name, reason):
                self.say(f"judged again: {key}")
        return 0

    # ---------- the record ----------

    def _evaluation(self, executions: Executions) -> str:
        """The last one in the record, unless another one is named. The beginning of a name is
        enough, if it is of a single one."""
        known = list(dict.fromkeys(key.evaluation for key, _ in executions.all()))
        asked: str | None = getattr(self.options, "evaluation", None)
        if asked in known:
            return asked
        found = [name for name in known if name.startswith(asked)] if asked else known[-1:]
        if not found:
            raise EvaluationError("there is no such evaluation in this folder")
        if len(found) > 1:
            raise EvaluationError(f"more than one evaluation begins with {asked}")
        return found[0]

    def resume(self) -> int:
        """Goes on after three interruptions in a row, once the cause was corrected."""
        with contextlib.closing(Workplace(self.folder)) as place:
            name = self._evaluation(place.executions)
            place.executions.resume(name, self.options.correction)
        return 0

    def void(self) -> int:
        """Takes back what a defect reached: the executions that stopped the evaluation, and the
        ones that are named, as ``baseline/model/case/1``."""
        with contextlib.closing(Workplace(self.folder)) as place:
            name, named = self._evaluation(place.executions), set(self.options.executions)
            keys = {str(k): k for k, _ in place.executions.all() if k.evaluation == name}
            if lost := named - keys.keys():
                raise EvaluationError(f"not in the record: {', '.join(sorted(lost))}")
            reached = [*place.executions.blocked(name), *(keys[one] for one in named)]
            place.executions.void(dict.fromkeys(reached), self.options.cause)
        return 0

    def extend(self) -> int:
        """More hours for a phase that passed its limit."""
        phase, hours, reason = self.options.phase, self.options.hours, self.options.reason
        with contextlib.closing(Workplace(self.folder)) as place:
            place.executions.extend(self._evaluation(place.executions), phase, hours, reason)
        return 0

    def report(self) -> int:
        """The page with the results, from the records of this folder. It only reads them, so it
        can be asked while something runs."""
        published = f0.RECORD if self.options.simulated else RESULTS
        folder = published if self.options.published else self.folder
        executions = Executions(Journal(folder / EXECUTIONS))
        facts = Facts(Journal(folder / FACTS))
        candidates = SIMULATED if self.options.simulated else Candidates.load()
        name, chosen = self._evaluation(executions), self.options.configuration
        report = Report(executions, facts, name, Frozen.load(FROZEN), candidates, chosen)
        print(report.page(), end="")
        return 0

    def publish(self) -> int:
        """Copies the records to the repository, at the end of a session (6.4). With
        ``--simulated``, the ones of an F0 that passed: without them no real model runs."""
        to = f0.RECORD if self.options.simulated else RESULTS
        if self.options.simulated:
            cases = load_all()
            name = self._evaluation(Executions(Journal(self.folder / EXECUTIONS)))
            if not f0.passed(name, cases, load_steps(cases), self.folder):
                raise PublishingError("only an F0 with every case as it should be is published")
        publish(self.folder, to, instead=self.options.simulated)
        self.say(f"{EXECUTIONS} and {FACTS} are in {to}: commit them")
        return 0

    def pack(self) -> int:
        """Everything private, in a file for the author to keep outside of the repository."""
        pack(self.folder, self.options.file)
        return 0


def folder_of(options: argparse.Namespace) -> Path:
    """What a simulated model did is never next to what a real one did."""
    usual = FOLDER.with_name(f"{FOLDER.name}-simulated") if options.simulated else FOLDER
    folder: Path = options.folder or usual
    return folder


def _known(names: Sequence[str], known: Mapping[str, object]) -> list[str]:
    """The ones that were asked for, or all of them."""
    if unknown := set(names) - known.keys():
        raise SessionError(f"not in the evaluator: {', '.join(sorted(unknown))}")
    return list(names) or list(known)


def parser() -> argparse.ArgumentParser:
    top = argparse.ArgumentParser(prog="docgen_eval", description=__doc__.partition("\n")[0])
    top.add_argument("--folder", type=Path, help=f"of the evaluator alone (default: {FOLDER})")
    top.add_argument("--simulated", action="store_true", help="answers written by hand")
    top.add_argument("--ollama", type=Path, help="folder where Ollama is installed")
    top.add_argument("--models", type=Path, help="folder with the models of Ollama")
    top.add_argument("--commit", default="HEAD", help="of the DocGen that is evaluated")
    top.add_argument(
        "--packaged", action="store_true", help="the package of this checkout, only for tries"
    )
    commands = top.add_subparsers(dest="command", required=True)

    def command(name: str) -> argparse.ArgumentParser:
        help_text = (getattr(Commands, name).__doc__ or "").partition("\n\n")[0]
        return commands.add_parser(name, help=help_text, description=help_text)

    command("check")
    command("validate").add_argument("cases", nargs="*")
    drawing = command("draw")
    drawing.add_argument("--seed", help="default: the hash of the cases")
    drawing.add_argument("--again", action="store_true")
    command("record").add_argument("steps", nargs="*")
    command("f0").add_argument("cases", nargs="*")
    command("run").add_argument("phase", choices=PHASES)
    judging = command("judge")
    judging.add_argument("case")
    judging.add_argument("--reason", required=True)

    resuming, voiding, extending = command("resume"), command("void"), command("extend")
    resuming.add_argument("--correction", required=True)
    voiding.add_argument("executions", nargs="*")
    voiding.add_argument("--cause", required=True)
    extending.add_argument("phase", choices=PHASES)
    extending.add_argument("--hours", type=float, required=True)
    extending.add_argument("--reason", required=True)
    reporting = command("report")
    reporting.add_argument("--published", action="store_true", help="the ones of the repository")
    reporting.add_argument(
        "--configuration",
        action="append",
        default=[],
        metavar="MODEL@DIGEST",
        help="the one that the phases are of, if a model has more than one. The beginning of its "
        "name is enough, and there may be one for each model",
    )
    for one in (resuming, voiding, extending, reporting):
        one.add_argument(
            "--evaluation", help="its name, or the beginning of it (default: the last one)"
        )
    command("publish")
    command("pack").add_argument("file", type=Path)
    return top


def main(arguments: Sequence[str] | None = None) -> int:
    options = parser().parse_args(arguments)
    if os.geteuid() != 0:
        print("error: only root can make the zones", file=sys.stderr)
        return 2
    # The users of the zones read what this one writes. What is private has a mode of its own.
    os.umask(0o022)
    own_mounts()
    try:
        status: int = getattr(Commands(options), options.command)()
    except STOPS as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    return status


if __name__ == "__main__":
    sys.exit(main())
