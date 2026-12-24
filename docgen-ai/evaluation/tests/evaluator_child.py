"""An evaluator of one execution, which stops at the plan. A test kills it in the middle."""

import json
import sys
from pathlib import Path

from docgen_eval.case import TASKS, Case
from docgen_eval.cgroups import Limits
from docgen_eval.evaluation import Key, Outcome, Workplace
from docgen_eval.execution import GIB, PROGRAMS_OF_CASES, Bounds, Conditions, Stage
from docgen_eval.product import Product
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
        with Stage(case, conditions, at) as stage:
            if problems := stage.unexpected(stage.set_up()):
                return Outcome("invalid", tuple(problems))
            code = stage.plan(timeout=90).code
            first = stage.first_request()
        assert first is not None
        result = {"product": product.id, "firstRequest": first.comparable_sha256, "code": code}
        return Outcome("concluded", (), result)

    place = Workplace(folder)
    list(place.run([KEY], execute))
    return place


if __name__ == "__main__":
    own_mounts()
    asked = json.loads(sys.argv[1])
    package, folder = Path(asked["product"]), Path(asked["folder"])
    run(Product.load(package), tuple(asked["ollama"]), asked["uid"], folder)
