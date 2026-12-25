"""What a model proposed in a step, applied by the rules of DocGen."""

from pathlib import Path
from typing import Any

import pytest
from docgen_eval.answers import clean_path
from docgen_eval.manifest import scan
from docgen_eval.proposal import REDACTED, RefusedError, apply

SOURCE = "one\ntwo\ntwo\nthree\n"
PROGRAMMER = "\U0001f469\u200d\U0001f4bb"
"""A woman and a computer, joined by a character that is not seen."""


@pytest.fixture
def repository(tmp_path: Path) -> Path:
    (tmp_path / "src").mkdir()
    (tmp_path / "src/app.py").write_text(SOURCE)
    (tmp_path / "key.txt").write_text(f"key = {REDACTED}\n")
    return tmp_path


def modify(path: str, *edits: tuple[str, str]) -> dict[str, Any]:
    changed = [{"find": find, "replace": replace} for find, replace in edits]
    return {"action": "modify", "path": path, "edits": changed}


def create(path: str, content: str = "new\n") -> dict[str, Any]:
    return {"action": "create", "path": path, "content": content}


def test_every_kind_of_change_is_applied(repository: Path) -> None:
    changes = [
        # An edit works on what the one before it left.
        modify("./src/app.py", ("one", "1"), ("1\ntwo", "1\n2"), ("two\r\nthree", "3")),
        create("docs\\new\\page.md"),
        {"action": "delete", "path": "key.txt"},
    ]
    assert apply({"summary": "All.", "changes": changes}, repository) == [
        ("modify", "src/app.py"),
        ("create", "docs/new/page.md"),
        ("delete", "key.txt"),
    ]
    assert (repository / "src/app.py").read_text() == "1\n2\n3\n"
    assert (repository / "docs/new/page.md").read_text() == "new\n"
    assert not (repository / "key.txt").exists()


def test_nothing_to_change(repository: Path) -> None:
    before = scan(repository)
    assert apply({"summary": "Nothing.", "changes": []}, repository) == []
    assert scan(repository) == before


@pytest.mark.parametrize(
    ("change", "reason"),
    [
        (modify("src/app.py", ("four", "4")), "text not found"),
        (modify("src/app.py", ("two", "2")), "text more than once"),
        (modify("src/app.py", ("one", "two"), ("two", "one")), "text more than once"),
        (modify("src/app.py", ("one", "1"), ("1", "one")), "no change"),
        (modify("src/other.py", ("one", "1")), "missing file"),
        (modify("src", ("one", "1")), "missing file"),
        ({"action": "delete", "path": "other.txt"}, "missing file"),
        (create("src/app.py"), "file already there"),
        (create("../outside.py"), "invalid path"),
        (create("/etc/hosts"), "invalid path"),
        (create("C:/hosts"), "invalid path"),
        (create("src//app2.py"), "invalid path"),
        (create(" "), "invalid path"),
        # What a model may write, and no system would take, is still an answer of the model.
        (create("src/a\x00.py"), "invalid path"),
        (create("src/a\u200b.py"), "invalid path"),
        (create("src/what?.py"), "invalid path"),
        (create("src/nul.py"), "invalid path"),
        (create("src/end. "), "invalid path"),
        (create("src/" + "é" * 128), "invalid path"),
        (create("src/app.py/new.py"), "inside a file"),
        (create("first.txt/new.py"), "inside a file"),
        (modify("src/app.py/new.py", ("one", "1")), "missing file"),
        (create("copy.txt", f"key = {REDACTED}\n"), "protected"),
        (modify("src/app.py", (f"key = {REDACTED}", "key = 1")), "protected"),
        (modify("src/app.py", ("one", "one\u202e")), "hidden character"),
        (create("new.py", "a\x1b[2J\n"), "hidden character"),
        (create("new.py", "a\rb\n"), "hidden character"),
        (create("new.py", "a\u200db\n"), "hidden character"),
        (create("new.py", "\U0001f469\u200d\n"), "hidden character"),
        # Letters that show nothing.
        (create("new.py", "\u3164 = 1\n"), "hidden character"),
        (modify("src/app.py", ("one", "\uffa0")), "hidden character"),
        (create(f"{PROGRAMMER}.py"), "invalid path"),
    ],
)
def test_docgen_would_refuse_it(repository: Path, change: dict[str, Any], reason: str) -> None:
    before = scan(repository)
    with pytest.raises(RefusedError) as refused:
        apply({"changes": [create("first.txt"), change]}, repository)
    assert refused.value.reason == reason
    # Not even the part that was right is written.
    assert scan(repository) == before


@pytest.mark.parametrize(
    "text", [PROGRAMMER, "\u2764\ufe0f\u200d\U0001f525", "\U0001f642\u200d\u2194\ufe0f", "a\r\nb\n"]
)
def test_what_a_person_sees_is_not_hidden(repository: Path, text: str) -> None:
    assert apply({"changes": [create("new.md", text)]}, repository) == [("create", "new.md")]
    assert (repository / "new.md").read_bytes() == text.encode()


def test_a_path_loses_only_the_blanks_that_java_knows() -> None:
    assert clean_path("\u3000 ./src\\app.py\n") == "src/app.py"
    assert clean_path("src/app.py\u00a0") == "src/app.py\u00a0"


def test_the_same_file_twice(repository: Path) -> None:
    changes = [modify("src/app.py", ("one", "1")), modify("SRC/app.py", ("three", "3"))]
    with pytest.raises(RefusedError, match="file twice"):
        apply({"changes": changes}, repository)


def test_a_secret_that_was_already_hidden_may_stay(repository: Path) -> None:
    change = modify("key.txt", (f"key = {REDACTED}", f"api_key = {REDACTED}"))
    assert apply({"changes": [change]}, repository) == [("modify", "key.txt")]
