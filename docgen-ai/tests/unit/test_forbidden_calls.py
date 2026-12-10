"""The engine never runs commands or deserializes code (security rules of docgen-ai)."""

import ast
from pathlib import Path

import pytest

SOURCES = sorted((Path(__file__).resolve().parents[2] / "src").rglob("*.py"))
FORBIDDEN_MODULES = {"subprocess", "pickle", "marshal", "shelve", "ctypes", "pty"}
FORBIDDEN_CALLS = {"eval", "exec", "compile", "__import__"}
FORBIDDEN_ATTRIBUTES = {
    ("os", "system"),
    ("os", "popen"),
    ("os", "execv"),
    ("os", "execve"),
    ("os", "spawnv"),
    ("os", "startfile"),
}


def violations(source: Path) -> list[str]:
    found = []
    for node in ast.walk(ast.parse(source.read_text(encoding="utf-8"))):
        if isinstance(node, ast.Import):
            found += [a.name for a in node.names if a.name.split(".")[0] in FORBIDDEN_MODULES]
        elif isinstance(node, ast.ImportFrom) and (node.module or "").split(".")[0] in (
            FORBIDDEN_MODULES
        ):
            found.append(str(node.module))
        elif (
            isinstance(node, ast.Call)
            and isinstance(node.func, ast.Name)
            and node.func.id in FORBIDDEN_CALLS
        ):
            found.append(node.func.id)
        elif (
            isinstance(node, ast.Attribute)
            and isinstance(node.value, ast.Name)
            and (node.value.id, node.attr) in FORBIDDEN_ATTRIBUTES
        ):
            found.append(f"{node.value.id}.{node.attr}")
    return found


def test_sources_were_found() -> None:
    assert len(SOURCES) > 5


@pytest.mark.parametrize("source", SOURCES, ids=lambda path: path.name)
def test_no_command_execution_or_code_loading(source: Path) -> None:
    assert violations(source) == []


def test_the_check_detects_violations(tmp_path: Path) -> None:
    sample = tmp_path / "sample.py"
    sample.write_text("import subprocess\nimport os\nos.system('x')\neval('1')\n")

    assert set(violations(sample)) == {"subprocess", "os.system", "eval"}
