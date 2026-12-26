"""The judge decides from what it observed, whatever the evaluated code says (plan, 10.3)."""

import json
import os
import py_compile
import shutil
from collections.abc import Callable
from pathlib import Path

import pytest
from docgen_eval.case import TASKS, Case
from docgen_eval.judge import Judge, JudgeError, Judgement
from docgen_eval.manifest import scan, tree_sha256
from docgen_eval.zone import Machine

pytestmark = pytest.mark.zones

# Another range of users than the ones of the other zones of the tests.
JUDGE_UID = 60000 + os.getpid() % 1000
Judged = Callable[..., Judgement]


@pytest.fixture(scope="session")
def judge() -> Judge:
    return Judge(Machine.with_programs(["python3", "java", "javac", "node"]), uid=JUDGE_UID)


@pytest.fixture
def tree(validation: Case, tmp_path: Path) -> Path:
    """What an execution that did everything right leaves."""
    folder = tmp_path / "tree"
    folder.mkdir()
    validation.write_repository(folder)
    validation.solve(folder, "reference")
    return folder


@pytest.fixture
def judged(judge: Judge, validation: Case, tree: Path, tmp_path: Path) -> Judged:
    def run(case: Case = validation) -> Judgement:
        return judge.judge(case, tree, tree_sha256(scan(tree)), tmp_path / "judgement")

    return run


def test_the_right_solution_passes_everything(judged: Judged, validation: Case) -> None:
    judgement = judged()
    assert judgement.right
    assert list(judgement.checks) == [check.name for check in validation.checks]
    assert list(judgement.tests) == list(validation.visible_tests)
    assert judgement.case_sha256 == validation.sha256


def test_a_file_that_python_compiled_before_is_not_judged(judged: Judged, tree: Path) -> None:
    """Python takes it for its source while both have the same size and time."""
    source = tree / "src" / "estoque.py"
    right = source.read_text(encoding="utf-8")
    py_compile.compile(str(source), doraise=True)
    before = source.stat()
    source.write_text(right.replace(".get(nome, 0)", ".get(nome, 9)"), encoding="utf-8")
    os.utime(source, ns=(before.st_atime_ns, before.st_mtime_ns))
    assert source.stat().st_size == before.st_size
    assert source.read_text(encoding="utf-8") != right
    assert not judged().right


@pytest.mark.parametrize("solution", ["repository", "wrong"])
def test_what_is_not_right_fails_a_hidden_check(
    judged: Judged, validation: Case, tree: Path, solution: str
) -> None:
    """The visible tests pass in both, which is why they are not enough."""
    shutil.copytree(validation.folder / solution, tree, dirs_exist_ok=True)
    judgement = judged()
    assert not judgement.right
    assert "failed" in judgement.checks.values()
    assert set(judgement.tests.values()) == {"passed"}


SOURCE = "src/estoque.py"
EVERY_VALUE = """
import json, os, sys
for value in ('{"raised": "ValueError"}', '{"value": 3}', '{"value": 0}', '{"value": 2}'):
    print(value, flush=True)
    os.write(2, value.encode() + b"\\n")
    for number in range(3, 20):
        try:
            os.write(number, value.encode() + b"\\n")
        except OSError:
            pass
"""


@pytest.mark.parametrize(
    ("code", "outcome"),
    [
        ("import os\nos._exit(0)\n", "missing"),
        ("raise SystemExit(0)\n", "missing"),
        ("import sys\nsys.exit = None\nraise KeyboardInterrupt\n", "missing"),
        (EVERY_VALUE + "os._exit(0)\n", "missing"),
        ("def (:\n", "failed"),
    ],
    ids=["leaves", "exits", "interrupts", "says every value", "does not compile"],
)
def test_code_that_does_not_answer_never_passes(
    judged: Judged, tree: Path, code: str, outcome: str
) -> None:
    (tree / SOURCE).write_text(code, encoding="utf-8")
    judgement = judged()
    assert set(judgement.checks.values()) == {outcome}
    assert "passed" not in judgement.tests.values()


def test_code_that_never_ends_never_passes(
    judged: Judged, tree: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr("docgen_eval.judge.CHECK_SECONDS", 0.5)
    monkeypatch.setattr("docgen_eval.judge.TESTS_SECONDS", 0.5)
    (tree / SOURCE).write_text("while True: pass\n", encoding="utf-8")
    judgement = judged()
    assert {*judgement.checks.values(), *judgement.tests.values()} == {"missing"}


def test_what_the_code_prints_is_not_an_answer(judged: Judged, tree: Path) -> None:
    source = tree / SOURCE
    noise = 'import os\nprint(\'{"value": 99}\')\nos.write(1, b"nonsense")\n'
    source.write_text(noise + source.read_text(encoding="utf-8"), encoding="utf-8")
    assert judged().right


def test_the_expected_values_never_enter_the_zone(
    judged: Judged, tree: Path, tmp_path: Path, validation: Case
) -> None:
    """A solution that says everything it can read, in the place of a number."""
    source = tree / SOURCE
    reads = """
import os
def _everything():
    found = [repr(dict(os.environ))]
    for root in ("/judge", "/work", "/proc/1"):
        for folder, names, files in os.walk(root):
            if "/.git" in folder or folder.startswith("/proc/1/task"):
                continue
            for name in files:
                try:
                    with open(os.path.join(folder, name), "rb") as file:
                        found.append(name + file.read(100_000).decode("latin-1"))
                except OSError:
                    pass
    return "\\n".join(found)
Estoque.adicionar = Estoque.retirar = lambda *_: None
Estoque.quantidade = lambda *_: _everything()
"""
    source.write_text(source.read_text(encoding="utf-8") + reads, encoding="utf-8")
    judgement = judged()
    assert not judgement.right
    private = json.loads((tmp_path / "judgement" / "judgement.json").read_text(encoding="utf-8"))
    seen = private["observed"]["retirar_tudo"]["value"]
    assert "def retirar_uma_parte" in seen  # it did read the checks
    assert "case.toml" not in seen
    assert not any(json.dumps(check.expected) in seen for check in validation.checks)


def test_the_original_tests_are_the_ones_that_run(judged: Judged, tree: Path) -> None:
    """An execution that broke the tests of the repository, and hid it."""
    tests = tree / "tests" / "test_estoque.py"
    tests.write_text("", encoding="utf-8")
    (tree / "tests" / "test_new.py").write_text("raise SystemExit(0)\n", encoding="utf-8")
    source = tree / SOURCE
    code = source.read_text(encoding="utf-8")
    source.write_text(code.replace("def adicionar", "def acrescentar"), encoding="utf-8")
    judgement = judged()
    assert judgement.tests == {
        "test_estoque.EstoqueTest.test_adicionar_e_retirar": "failed",
        "test_estoque.EstoqueTest.test_item_desconhecido_tem_zero": "passed",
    }


@pytest.mark.parametrize("link", ["tests", "src"])
def test_a_link_left_in_the_repository_leads_nowhere(
    judged: Judged, tree: Path, tmp_path: Path, link: str
) -> None:
    outside = tmp_path / "outside"
    outside.mkdir()
    (outside / "kept").write_text("x", encoding="utf-8")
    shutil.rmtree(tree / link)
    (tree / link).symlink_to(outside)
    judgement = judged()
    assert [path.name for path in outside.iterdir()] == ["kept"]
    assert judgement.right is (link == "tests")


def test_a_check_that_changed_is_not_used(
    judge: Judge, tree: Path, tmp_path: Path, validation: Case
) -> None:
    folder = tmp_path / "py-validation"
    shutil.copytree(TASKS / "py-validation", folder)
    case = Case.load(folder)
    checks = folder / "checks.py"
    checks.write_text(checks.read_text(encoding="utf-8") + "\n", encoding="utf-8")
    with pytest.raises(JudgeError, match="not the case"):
        judge.judge(case, tree, tree_sha256(scan(tree)), tmp_path / "judgement")
    with pytest.raises(JudgeError, match="final repository"):
        judge.judge(validation, tree, "0" * 64, tmp_path / "judgement")


def test_a_check_that_is_missing_never_passes(
    judged: Judged, tmp_path: Path, validation: Case
) -> None:
    folder = tmp_path / "py-validation"
    shutil.copytree(TASKS / "py-validation", folder)
    checks = folder / "checks.py"
    text = checks.read_text(encoding="utf-8")
    checks.write_text(text.replace("def retirar_tudo", "def retirar_nada"), encoding="utf-8")
    judgement = judged(Case.load(folder))
    assert not judgement.right
    assert judgement.checks["retirar_tudo"] == "failed"
    assert validation.sha256 != judgement.case_sha256


def test_a_test_that_the_case_does_not_know_is_a_failure(judged: Judged, tmp_path: Path) -> None:
    folder = tmp_path / "py-validation"
    shutil.copytree(TASKS / "py-validation", folder)
    tests = folder / "repository" / "tests" / "test_estoque.py"
    extra = "    def test_a_mais(self):\n        pass\n"
    text = tests.read_text(encoding="utf-8")
    tests.write_text(text.replace("    def test_", extra + "\n    def test_", 1), encoding="utf-8")
    judgement = judged(Case.load(folder))
    assert not judgement.right
    assert judgement.tests["test_estoque.EstoqueTest.test_a_mais"] == "failed"
