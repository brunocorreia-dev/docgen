"""A session that is already open, with no zone and no package.

As a program it is an evaluator of one execution, and a test kills it while the model has the case.
"""

import json
import sys
from collections.abc import Callable, Iterator, Mapping
from pathlib import Path
from types import SimpleNamespace
from typing import Any

from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.facts import Facts
from docgen_eval.httpd import Address
from docgen_eval.inference import Server
from docgen_eval.journal import Journal
from docgen_eval.product import Origin, Product
from docgen_eval.provider import Provider
from docgen_eval.publishing import FACTS
from docgen_eval.session import Session, Setting

MODEL = "fake:1b"
WINDOW = 8192
CONTENT = "What the case asks, and its files."
"""In the place of what a real model would learn of a case."""


def opened(folder: Path, ollama: Address, *, simulated: bool = True) -> Session:
    """Whoever answers is the fake one. ``simulated`` is what the evaluator takes it for: nothing
    is known of a real model that is not known here of one that says it is real."""
    origin = Origin("1" * 40, True, "0.1.0", "1.7", {}, "b" * 64)
    session = Session(Setting(folder, Product(folder, origin), Server((), (), simulated=simulated)))
    session.version, session.evaluation, session.f0_passed = "0.40.25", "e1", True
    session.workplace = Workplace(folder)
    session.facts = Facts(Journal(folder / FACTS))
    about = {"provider": Provider(ollama, simulated=simulated), "starts": 1, "ready": lambda: None}
    session.inference = SimpleNamespace(**about)  # type: ignore[assignment]
    return session


def ask(session: Session) -> None:
    """The model gets the case, as it does from a trial."""
    request = {"model": MODEL, "messages": [{"role": "user", "content": CONTENT}], "stream": False}
    session.provider.renew(MODEL, WINDOW)
    status, _ = session.provider.ask("POST /api/chat", {**request, "options": {"num_ctx": WINDOW}})
    assert status == 200


def run(
    session: Session,
    case: str,
    end: Callable[[], Outcome] = lambda: Outcome("concluded", (), {"success": True}),
    *,
    of: Any = "baseline",
) -> Iterator[tuple[Key, Outcome]]:
    """One key, whose trial shows the case and then ends like that."""

    def trial(*_: Any) -> Outcome:
        ask(session)
        return end()

    session._trial = lambda _: trial  # type: ignore[assignment,method-assign,return-value]
    return session.run([Key("e1", of, session.configuration(MODEL), case, 1)])


def main(asked: Mapping[str, Any]) -> None:
    where = Path(asked["folder"]), tuple(asked["ollama"])
    next(run(opened(*where, simulated=asked["simulated"]), asked["case"]))  # type: ignore[arg-type]


if __name__ == "__main__":
    main(json.loads(sys.argv[1]))
