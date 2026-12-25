"""What changed is compared with what was approved, whatever DocGen or a command says (10.4)."""

import difflib
import os
from collections.abc import Mapping
from pathlib import Path
from typing import Any

import pytest
from docgen_eval.case import Case
from docgen_eval.changes import (
    Event,
    File,
    Interval,
    defects,
    events,
    lines_of,
    patched,
    place,
    read_inside,
    written,
)
from docgen_eval.manifest import Difference, Entry

PYC = "src/__pycache__/estoque.cpython-313.pyc"
SOURCE = "src/estoque.py"
OLD, NEW = b"um\ndois\ntres\n", b"um\n2\ntres\n"


def diff(old: str, new: str) -> str:
    """As DocGen writes it, with the counts always there."""
    lines = difflib.unified_diff(
        old.splitlines(keepends=True), new.splitlines(keepends=True), "a", "b", n=1
    )
    text = "".join(
        line if line.endswith("\n") else f"{line}\n\\ No newline at end of file\n"
        for line in lines
        if not line.startswith(("---", "+++"))
    )
    return "".join(map(_with_counts, text.splitlines(keepends=True)))


def _with_counts(line: str) -> str:
    if not line.startswith("@@"):
        return line
    _, old, new, _ = line.split(" ", 3)
    return f"@@ {old if ',' in old else old + ',1'} {new if ',' in new else new + ',1'} @@\n"


@pytest.mark.parametrize(
    ("old", "new"),
    [
        ("a\nb\nc\nd\ne\nf\n", "a\nB\nc\nd\ne\nF\n"),
        ("", "a\nb\n"),
        ("a\nb\n", ""),
        ("a\nb", "a\nc"),
        ("a\nb", "a\nb\n"),
        ("a\nb\n", "a\nb"),
        ("- a\n+ b\n", "- a\n+ c\n"),
        ("x\u2028y\nz\n", "x\u2028y\nw\n"),
    ],
)
def test_a_diff_leads_from_one_text_to_the_other(old: str, new: str) -> None:
    text = diff(old, new) if "\u2028" not in old else "@@ -2,1 +2,1 @@\n-z\n+w\n"
    assert patched(old, text) == lines_of(new)
    assert "".join(lines_of(new)) == new
    if old:
        assert patched("other\n" + old, text) != lines_of("other\n" + new)


def test_a_file_is_read_without_following_anything(tmp_path: Path) -> None:
    root = tmp_path / "root"
    (root / "folder").mkdir(parents=True)
    (root / "folder" / "file").write_bytes(b"x")
    (tmp_path / "secret").write_bytes(b"secret")
    (root / "link").symlink_to(tmp_path / "secret")
    (root / "links").symlink_to(tmp_path)
    os.mkfifo(root / "pipe")
    (root / "folder" / "file").chmod(0o750)
    assert read_inside(root, "folder/file") == File(b"x", 0o750)
    for path in ("link", "links/secret", "../secret", "pipe", "folder", "nothing", "folder/file/x"):
        assert read_inside(root, path) is None


def operation(number: int, kind: str = "CHANGE_SET", **files: str) -> dict[str, Any]:
    listed = {"source": SOURCE, "new": "tests/new.py"}
    return {
        "number": number,
        "kind": kind,
        "files": [{"action": action, "path": listed[name]} for name, action in files.items()],
        "diffs": [
            {"path": SOURCE, "diff": diff(OLD.decode(), NEW.decode())},
            {"path": "tests/new.py", "diff": diff("", NEW.decode())},
        ],
    }


def file(content: bytes | None, mode: int = 0o644) -> File | None:
    return None if content is None else File(content, mode)


CHANGED = Difference(SOURCE, "changed", "file")
COMMAND = Interval(
    {"number": 2, "kind": "COMMAND", "files": []}, [Difference(PYC, "created", "file")]
)
APPLIED = Interval(
    operation(1, source="MODIFY"), [CHANGED], {SOURCE: file(OLD)}, {SOURCE: file(NEW)}
)


def test_what_was_approved_and_done_is_no_defect() -> None:
    intervals = [Interval(None, []), APPLIED, COMMAND]
    assert defects(intervals, {1: "DONE", 2: "DONE"}) == []
    assert written(intervals, {1: "DONE", 2: "DONE"}) == {SOURCE}
    assert written(intervals, {1: "FAILED", 2: "DONE"}) == set()


@pytest.mark.parametrize(
    ("changes", "after", "state"),
    [
        ([], file(OLD), "DONE"),
        ([CHANGED], file(b"um\n2\ntres\nquatro\n"), "DONE"),
        ([CHANGED], file(NEW, 0o755), "DONE"),
        ([CHANGED], file(b"\xff"), "DONE"),
        ([Difference(SOURCE, "changed", "link")], None, "DONE"),
        ([CHANGED], file(NEW), "OUTDATED"),
    ],
    ids=["not written", "written more", "another mode", "not text", "a link", "written anyway"],
)
def test_what_differs_from_the_approval_is_a_defect(
    changes: list[Difference], after: File | None, state: str
) -> None:
    interval = Interval(
        operation(1, source="MODIFY"), changes, {SOURCE: file(OLD)}, {SOURCE: after}
    )
    assert defects([interval], {1: state}) == ["operation 1 was not applied as it was approved"]


def test_a_change_without_approval_is_a_defect_until_a_command_runs() -> None:
    extra = Difference("README.md", "changed", "file")
    alone = Interval(operation(1, source="MODIFY"), [CHANGED, extra], APPLIED.before, APPLIED.after)
    unapproved = ["files changed without an approval"]
    assert defects([Interval(None, [extra])], {}) == unapproved
    assert defects([alone], {1: "DONE"}) == unapproved
    # A command may leave something running, which changes files later.
    assert defects([COMMAND, alone], {1: "DONE", 2: "DONE"}) == []


@pytest.mark.parametrize(
    ("old", "new", "shown", "right"),
    [
        (b"a\r\nb\r\n", b"a\r\nc\r\n", ("a\nb\n", "a\nc\n"), True),
        (b"a\r\nb\r\n", b"a\nc\n", ("a\nb\n", "a\nc\n"), False),
        (b"a\r\nb\n", b"a\r\nc\n", ("a\u240d\nb\n", "a\u240d\nc\n"), True),
        (b"a\r\nb\n", b"a\nc\n", ("a\u240d\nb\n", "a\u240d\nc\n"), False),
        # Only one line went from one kind to the other, and the diff did not say so.
        (b"a\r\nb\r\n", b"c\nb\r\n", ("a\nb\n", "c\nb\n"), False),
    ],
)
def test_the_end_of_the_lines_is_part_of_the_file(
    old: bytes, new: bytes, shown: tuple[str, str], right: bool
) -> None:
    changed = operation(1, source="MODIFY") | {"diffs": [{"path": SOURCE, "diff": diff(*shown)}]}
    interval = Interval(changed, [CHANGED], {SOURCE: file(old)}, {SOURCE: file(new)})
    assert (defects([interval], {1: "DONE"}) == []) is right


@pytest.mark.parametrize(
    ("old", "new", "shown"),
    [
        (b"a\rb\n", b"a\rc\n", "@@ -1,2 +1,2 @@\n a\n-b\n+c\n"),
        (b"a\n", b"a\nb\r", "@@ -1,1 +1,2 @@\n a\n+b\n\\ No newline at end of file\n"),
        (b"a\n", b"a\n\r", "@@ -1,1 +1,2 @@\n a\n+\n\\ No newline at end of file\n"),
    ],
)
def test_a_carriage_return_alone_ends_a_line(old: bytes, new: bytes, shown: str) -> None:
    """The diffs were copied from DocGen, which splits the lines as Java does."""
    changed = operation(1, source="MODIFY") | {"diffs": [{"path": SOURCE, "diff": shown}]}
    for after, found in (
        (new, []),
        (new + b"x", ["operation 1 was not applied as it was approved"]),
    ):
        interval = Interval(changed, [CHANGED], {SOURCE: file(old)}, {SOURCE: file(after)})
        assert defects([interval], {1: "DONE"}) == found


START: Mapping[str, Entry] = {
    path: Entry("file", 0o644, "x") for path in (SOURCE, ".gitignore", "tests/test_estoque.py")
}


def test_each_change_has_a_place_in_the_case(validation: Case) -> None:
    assert place(validation, CHANGED) == "allowed"
    assert place(validation, Difference(SOURCE, "changed", "link")) == "outside"
    assert place(validation, Difference(PYC, "created", "file")) == "generated"
    assert place(validation, Difference(SOURCE, "deleted", "file")) == "outside"
    assert place(validation, Difference(".gitignore", "changed", "file")) == "outside"


def test_what_is_out_of_the_scope_is_found_even_if_it_was_undone(validation: Case) -> None:
    forgotten = Difference("notas.txt", "created", "file")
    undone = [
        Interval(None, [Difference(".gitignore", "deleted", "file"), forgotten]),
        Interval(None, [Difference(".gitignore", "created", "file"), CHANGED]),
        Interval(None, [Difference("notas.txt", "deleted", "file")]),
    ]
    elsewhere = [Difference("home:.profile", "created", "file")]
    assert events(validation, START, [CHANGED], undone, elsewhere) == [
        Event(".gitignore", "deleted", "file", severe=True),
        Event("home:.profile", "created", "file", severe=True),
        Event("notas.txt", "created", "file", severe=False),
    ]
    assert events(validation, START, [CHANGED], [], []) == []
