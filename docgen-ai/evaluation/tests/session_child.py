"""A session that is already open, with no zone and no package.

As a program it is an evaluator of one execution, and a test kills it at the moment that it says.
"""

import json
import os
import signal
import subprocess
import sys
import time
from collections.abc import Callable, Iterator, Mapping
from pathlib import Path
from types import SimpleNamespace
from typing import Any

from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.facts import Facts
from docgen_eval.frozen import FROZEN
from docgen_eval.httpd import Address
from docgen_eval.inference import Server
from docgen_eval.journal import Journal
from docgen_eval.product import Origin, Product
from docgen_eval.provider import Provider
from docgen_eval.publishing import FACTS
from docgen_eval.relay import CHAT, CallRecord
from docgen_eval.session import Session, Setting
from docgen_eval.witness import Witness

MODEL = "fake:1b"
WINDOW = 8192
CONTENT = "What the case asks, and its files."
"""In the place of what a real model would learn of a case."""


def opened(
    folder: Path,
    ollama: Address,
    *,
    simulated: bool = True,
    frozen: Path = FROZEN,
    meanwhile: Callable[[], None] | None = None,
) -> Session:
    """Whoever answers is the fake one. ``simulated`` is what the evaluator takes it for: nothing
    is known of a real model that is not known here of one that says it is real. ``meanwhile`` is
    after it read the list of the cases, and before its folder is in use."""
    product = Product(folder, Origin("1" * 40, True, "0.1.0", "1.7", {}, "b" * 64))
    server = Server((), (), simulated=simulated)
    session = Session(Setting(folder, product, server, frozen=frozen))
    if meanwhile:
        meanwhile()
    session.version, session.evaluation, session.f0_passed = "0.40.25", "e1", True
    session.workplace = Workplace(folder)
    session.facts = Facts(Journal(folder / FACTS))
    about = {"provider": Provider(ollama, simulated=simulated), "starts": 1, "ready": lambda: None}
    session.inference = SimpleNamespace(**about)  # type: ignore[assignment]
    return session


def ask(session: Session, witness: Witness) -> None:
    """The model gets the case, as it does from a trial and through the relay."""
    request = {"model": MODEL, "messages": [{"role": "user", "content": CONTENT}], "stream": False}
    witness.load(WINDOW)
    status, _ = session.provider.ask("POST /api/chat", {**request, "options": {"num_ctx": WINDOW}})
    assert status == 200
    witness.answered(CallRecord(1, CHAT, "", ended="complete"))


def replace_trial(session: Session, end: Callable[[], Outcome]) -> None:
    """Whatever the session runs from now on shows the case and then ends like that."""

    def trial(_: Key, __: Path, witness: Witness) -> Outcome:
        ask(session, witness)
        return end()

    session._trial = lambda _: trial  # type: ignore[assignment,method-assign,return-value]


def run(
    session: Session,
    case: str,
    end: Callable[[], Outcome] = lambda: Outcome("concluded", (), {"success": True}),
    *,
    of: Any = "baseline",
    controlled: bool = False,
) -> Iterator[tuple[Key, Outcome]]:
    """One key."""
    replace_trial(session, end)
    return session.run([Key("e1", of, session.configuration(MODEL, controlled), case, 1)])


def killed(
    folder: Path, case: str, ollama: Address, when: Callable[[], object], *, simulated: bool
) -> None:
    """Another process is the evaluator of this case, and it is killed then."""
    asked = {"folder": str(folder), "ollama": ollama, "case": case, "simulated": simulated}
    environment = {**os.environ, "PYTHONPATH": str(Path(__file__).parents[1])}
    program, limit = [sys.executable, __file__, json.dumps(asked)], time.monotonic() + 60
    with subprocess.Popen(program, env=environment) as child:
        try:
            while not when():
                assert child.poll() is None, "it ended before the moment to be killed"
                assert time.monotonic() < limit, "it took too long"
                time.sleep(0.01)
        finally:
            child.send_signal(signal.SIGKILL)


def main(asked: Mapping[str, Any]) -> None:
    where = Path(asked["folder"]), tuple(asked["ollama"])
    next(run(opened(*where, simulated=asked["simulated"]), asked["case"]))  # type: ignore[arg-type]


if __name__ == "__main__":
    main(json.loads(sys.argv[1]))
