"""An evaluator of one execution, which stops at the plan. A test kills it in the middle. It takes
the fake model for a real one."""

import json
import sys
from pathlib import Path

from docgen_eval.case import TASKS, Case
from docgen_eval.cgroups import Limits
from docgen_eval.evaluation import Exposure, Key, Outcome, Workplace
from docgen_eval.execution import (
    CONTEXT_WINDOW,
    GIB,
    PROGRAMS_OF_CASES,
    Bounds,
    Conditions,
    Stage,
)
from docgen_eval.facts import Facts
from docgen_eval.fake_ollama import FakeModel
from docgen_eval.journal import Journal
from docgen_eval.product import Product
from docgen_eval.provider import Provider
from docgen_eval.publishing import FACTS
from docgen_eval.witness import Witness
from docgen_eval.zone import Machine, own_mounts

KEY = Key("e1", "baseline", "docgen+fake:1b", "py-validation", 1)


def run(product: Product, ollama: tuple[str, int], uid: int, folder: Path) -> Workplace:
    case = Case.load(TASKS / KEY.case)
    conditions = Conditions(
        product=product,
        model="fake:1b",
        ollama=ollama,
        machine=Machine.with_programs(PROGRAMS_OF_CASES),
        uid=uid,
        bounds=Bounds(zone=Limits(memory=3 * GIB, processes=512, cpus=4), disk=GIB // 2),
    )

    def execute(key: Key, at: Path) -> Outcome:
        witness = Witness(Provider(ollama), "fake:1b", FakeModel().digest)
        with Stage(case, conditions, at) as stage:
            if problems := stage.unexpected(stage.set_up()):
                return Outcome("invalid", tuple(problems))
            witness.load(CONTEXT_WINDOW)
            stage.relay.answered = witness.answered
            code = stage.plan(timeout=90).code
            first = stage.first_request()
        assert first is not None
        result = {"product": product.id, "firstRequest": first.comparable_sha256, "code": code}
        return witness.confirm(Outcome("concluded", (), result))

    place = Workplace(folder)
    facts = Facts(Journal(folder / FACTS)).add({"provider": {"simulated": False}})
    exposure = Exposure(facts, False, case.id, case.asked_sha256)
    list(place.run([KEY], execute, lambda _: exposure))
    return place


if __name__ == "__main__":
    own_mounts()
    asked = json.loads(sys.argv[1])
    package, folder = Path(asked["product"]), Path(asked["folder"])
    run(Product.load(package), tuple(asked["ollama"]), asked["uid"], folder)
