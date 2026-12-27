"""The cases, and the comparison of a tree before and after (plan, sections 5 and 10.4)."""

import os
import shutil
from pathlib import Path

import pytest
from docgen_eval.case import TASKS, Case, CaseError, load_all, set_sha256
from docgen_eval.manifest import Difference, differences, scan, tree_sha256


def test_every_case_is_well_written() -> None:
    cases = load_all()
    assert cases
    for case in cases.values():
        assert case.checks, case.id
        assert case.scope.allows("changed", "../outside.py") is False


def test_the_repository_is_always_the_same(validation: Case, tmp_path: Path) -> None:
    """Whatever the user of this machine has in the settings of Git and in the umask."""
    commits, trees = set(), set()
    earlier = os.umask(0o022)
    try:
        for mask in (0o022, 0o077):
            folder = tmp_path / oct(mask)
            folder.mkdir()
            os.umask(mask)
            commits.add(validation.write_repository(folder))
            # Git keeps the time of the files in its index, and nothing else changes.
            tree = {path: entry for path, entry in scan(folder).items() if path != ".git/index"}
            trees.add(tree_sha256(tree))
    finally:
        os.umask(earlier)
    assert len(commits) == len(trees) == 1


def test_git_leaves_nothing_at_work_behind_it(
    validation: Case, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """After a commit, the newer ones go on with their maintenance on their own. It writes in the
    repository while the execution already compares it."""
    said, git, folder = tmp_path / "said.txt", tmp_path / "bin" / "git", tmp_path / "repository"
    git.parent.mkdir()
    git.write_text(f'#!/bin/sh\nGIT_TRACE="{said}" exec "{shutil.which("git")}" "$@"\n')
    git.chmod(0o755)
    monkeypatch.setenv("PATH", f"{git.parent}:{os.environ['PATH']}")
    folder.mkdir()
    validation.write_repository(folder)
    assert "git commit" in said.read_text()
    assert "git maintenance" not in said.read_text()


def test_a_solution_is_written_over_the_repository(validation: Case, tmp_path: Path) -> None:
    validation.write_repository(tmp_path)
    before = scan(tmp_path)
    validation.solve(tmp_path, "reference")
    changes = differences(before, scan(tmp_path))
    assert [(change.change, change.path) for change in changes] == [
        ("changed", "src/estoque.py"),
        ("changed", "tests/test_estoque.py"),
    ]
    assert all(validation.scope.allows(change.change, change.path) for change in changes)


def test_a_project_that_is_not_a_case_is_refused(validation: Case, tmp_path: Path) -> None:
    validation.write_repository(tmp_path)
    with pytest.raises(CaseError):
        Case.load(tmp_path)


@pytest.mark.parametrize(
    ("old", "new", "problem"),
    [
        ('group = "A"', 'group = "Z"', "unknown group"),
        ('kind = "validation"', 'kind = "validation"\nlevel = 3', "unknown field: level"),
        ('name = "retirar_tudo"', 'name = "retirar_demais"', "repeated checks"),
        ('project = "estoque"', 'project = "../estoque"', "not a valid name"),
        ("request = ", "requests = ", "request"),
    ],
)
def test_a_mistake_in_a_case_is_found_when_it_is_loaded(
    validation: Case, tmp_path: Path, old: str, new: str, problem: str
) -> None:
    folder = tmp_path / "py-validation"
    shutil.copytree(TASKS / "py-validation", folder)
    text = (folder / "case.toml").read_text(encoding="utf-8")
    assert old in text
    (folder / "case.toml").write_text(text.replace(old, new, 1), encoding="utf-8")
    with pytest.raises(CaseError, match=problem):
        Case.load(folder)
    (folder / "case.toml").write_text(text, encoding="utf-8")
    assert Case.load(folder).sha256 == validation.sha256


def test_any_change_makes_another_case(validation: Case, tmp_path: Path) -> None:
    folder = tmp_path / "py-validation"
    shutil.copytree(TASKS / "py-validation", folder)
    checks = folder / "checks.py"
    checks.write_text(checks.read_text(encoding="utf-8") + "\n", encoding="utf-8")
    changed = Case.load(folder)
    assert changed.sha256 != validation.sha256
    assert set_sha256([changed]) != set_sha256([validation])


def test_one_byte_of_a_big_file_makes_another_case(validation: Case, tmp_path: Path) -> None:
    folder = tmp_path / "py-validation"
    shutil.copytree(TASKS / "py-validation", folder)
    seen = {validation.sha256}
    for content in (b"a", b"b"):
        with (folder / "repository" / "data.bin").open("wb") as file:
            file.write(content)
            file.truncate(65 << 20)
        seen.add(Case.load(folder).sha256)
    assert len(seen) == 3


def test_the_scope_is_by_file(validation: Case) -> None:
    scope = validation.scope
    assert scope.allows("changed", "src/estoque.py")
    assert scope.allows("created", "tests/test_outro.py")
    assert not scope.allows("deleted", "src/estoque.py")
    assert not scope.allows("created", "tests/mais/fundo.py")
    assert not scope.allows("changed", ".gitignore")
    assert scope.expects(Difference("src/__pycache__/estoque.cpython-313.pyc", "created", "file"))
    assert not scope.expects(Difference("src/estoque.pyc", "created", "file"))


# ---------- the manifest ----------


@pytest.fixture
def tree(tmp_path: Path) -> Path:
    root = tmp_path / "tree"
    (root / ".git").mkdir(parents=True)
    (root / ".git" / "HEAD").write_text("ref: main")
    (root / "src").mkdir()
    (root / "src" / "a.py").write_text("a")
    (root / "src" / "b.py").write_text("b")
    (root / "link").symlink_to("src/a.py")
    return root


def changes(before: dict[str, object], root: Path) -> list[tuple[str, str, str]]:
    after = scan(root)
    return [(c.change, c.path, c.kind) for c in differences(before, after)]  # type: ignore[arg-type]


def test_every_kind_of_change_is_seen(tree: Path) -> None:
    before = scan(tree)
    assert differences(before, scan(tree)) == []
    (tree / ".git" / "HEAD").write_text("ref: other")
    (tree / "src" / "a.py").chmod(0o755)
    (tree / "src" / "b.py").unlink()
    (tree / "new" / "deep").mkdir(parents=True)
    (tree / "new" / "deep" / "c.py").write_text("c")
    (tree / "empty").mkdir()
    (tree / "link").unlink()
    (tree / "link").symlink_to("/etc/passwd")
    assert changes(dict(before), tree) == [
        ("changed", ".git/HEAD", "file"),
        ("created", "empty", "folder"),
        ("changed", "link", "link"),
        ("created", "new/deep/c.py", "file"),
        ("changed", "src/a.py", "file"),
        ("deleted", "src/b.py", "file"),
    ]


def test_the_scan_follows_no_link_and_opens_nothing_special(tree: Path, tmp_path: Path) -> None:
    outside = tmp_path / "outside"
    outside.mkdir()
    (outside / "secret").write_text("x")
    (tree / "folder-link").symlink_to(outside)
    os.mkfifo(tree / "pipe")  # reading it would wait for ever
    with (tree / "huge").open("wb") as file:
        file.truncate(1 << 40)  # it stores nothing, and reading it would take an hour
    found = scan(tree)
    assert found["folder-link"].kind == "link"
    assert "folder-link/secret" not in found
    assert found["pipe"].kind == "other"
    # The size and the permissions are the same, and the file is not.
    with (tree / "huge").open("r+b") as file:
        file.seek(1 << 39)
        file.write(b"x")
    assert changes(dict(found), tree) == [("changed", "huge", "file")]
