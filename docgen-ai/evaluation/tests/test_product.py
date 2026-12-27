"""The package under evaluation is the one of its commit, and its answers are read correctly."""

import json
import os
import subprocess
import sys
import time
from collections.abc import Callable, Sequence
from dataclasses import asdict, replace
from pathlib import Path

import pytest
from docgen_eval import product as products
from docgen_eval.docgen import _error, _name, _with_json
from docgen_eval.manifest import scan, tree_sha256
from docgen_eval.product import (
    ENGINE,
    IMAGE,
    MODULES,
    Origin,
    Product,
    ProductError,
    _check_origin,
    last_change,
)
from test_relay import wait_for


def test_the_package_knows_where_it_came_from(product: Product) -> None:
    origin = product.origin
    assert len(origin.commit) == 40
    assert origin.clean is False  # the package of a working folder is never published
    assert (product.package / "bin" / "docgen-cli").is_file()
    assert {"planner-step-v1", "executor-step-v1"} <= set(origin.prompts)
    assert set(product.prompts) == set(origin.prompts.values())


def test_the_evaluator_is_not_in_the_package(product: Product) -> None:
    """The names inside a jar, or inside the program of the engine, are there as plain text."""
    files = [path for path in product.package.rglob("*") if path.is_file()]
    texts = {path: path.read_bytes() for path in files if not path.is_symlink()}
    assert any(b"docgen_ai" in text for text in texts.values())
    assert any(b"io/github/brunocorreiadev/docgen" in text for text in texts.values())
    assert not [path for path, text in texts.items() if b"docgen_eval" in text]
    assert not [path for path in files if "evaluation" in path.relative_to(product.package).parts]


def test_a_package_that_changed_is_refused(tmp_path: Path) -> None:
    folder = tmp_path / "product"
    (folder / "package").mkdir(parents=True)
    (folder / "package" / "docgen.jar").write_text("1")
    # The classes of Java are a file of this size.
    modules = folder / "package" / "modules"
    with modules.open("wb") as file:
        file.truncate(75 << 20)
    origin = Origin("c" * 40, True, "0.1.0", "1.7", {}, tree_sha256(scan(folder / "package")))
    (folder / "product.json").write_text(json.dumps(asdict(origin)))
    assert Product.load(folder).origin == origin

    with modules.open("r+b") as file:
        file.seek(40 << 20)
        file.write(b"2")
    with pytest.raises(ProductError, match="changed"):
        Product.load(folder)
    os.truncate(modules, 0)
    os.truncate(modules, 75 << 20)
    assert Product.load(folder).origin == origin

    (folder / "package" / "docgen.jar").write_text("2")
    with pytest.raises(ProductError, match="changed"):
        Product.load(folder)


def git(folder: Path, *arguments: str) -> str:
    settings = ("user.name=x", "user.email=x@localhost", "commit.gpgsign=false")
    command = ["git", *(word for setting in settings for word in ("-c", setting)), *arguments]
    done = subprocess.run(command, cwd=folder, capture_output=True, text=True, check=True)
    return done.stdout.strip()


def repository(folder: Path) -> Callable[[str], str]:
    """A repository of its own, and how to commit a change to one of its files."""

    def commit(path: str) -> str:
        file = folder / path
        file.parent.mkdir(parents=True, exist_ok=True)
        with file.open("a") as text:
            text.write("another line\n")
        git(folder, "add", "--all")
        git(folder, "commit", "--quiet", "--message", path)
        return git(folder, "rev-parse", "HEAD")

    folder.mkdir()
    git(folder, "init", "--quiet")
    return commit


def test_a_commit_that_leaves_the_product_as_it_was_does_not_make_another(tmp_path: Path) -> None:
    folder = tmp_path / "checkout"
    commit = repository(folder)
    first = commit("docgen-backend/src/Main.java")
    for path in (
        *("docs/results.md", ".github/workflows/ci.yml", "README.md", "docgen-ai/README.md"),
        "docgen-ai/evaluation/results/executions.jsonl",
    ):
        commit(path)
        assert last_change(folder, "HEAD") == first
    # What nobody thought of counts, and so does a text that goes into the package.
    for path in ("a-new-module/Main.java", "infrastructure/legal/LICENSE.md", "pom.xml"):
        new = commit(path)
        assert last_change(folder, "HEAD") == new
    assert last_change(folder, first) == first
    with pytest.raises(ProductError, match="git failed"):
        last_change(folder, "no-such-commit")


def test_a_history_that_was_cut_does_not_name_the_product(tmp_path: Path) -> None:
    commit = repository(tmp_path / "whole")
    commit("docgen-backend/src/Main.java")
    for number in range(3):
        commit(f"docs/{number}.md")
    git(tmp_path, "clone", "--quiet", "--depth=2", (tmp_path / "whole").as_uri(), "cut")
    with pytest.raises(ProductError, match="--unshallow"):
        last_change(tmp_path / "cut", "HEAD")


def test_a_clean_package_is_built_only_once(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    store, checkout = tmp_path / "store", tmp_path / "checkout"
    commit = repository(checkout)("Main.java")
    for text, clean in (("of a working folder", False), ("clean", True)):
        partial = store / text
        (partial / "package").mkdir(parents=True)
        (partial / "package" / "docgen.jar").write_text(text)
        digest = tree_sha256(scan(partial / "package"))
        origin = Origin(commit, clean, "0.1.0", "1.7", {}, digest)
        (partial / "product.json").write_text(json.dumps(asdict(origin)))
        partial.rename(store / f"{commit[:12]}-{digest[:12]}")

    built = []
    monkeypatch.setattr(Product, "build", lambda *arguments: built.append(arguments))
    product = Product.of(store, checkout, "HEAD")
    assert product.origin.clean
    # Another machine builds other bytes of the same commit, and goes on with the same record.
    assert product.id == commit
    assert built == []
    another = repository(tmp_path / "another")("Another.java")
    Product.of(store, tmp_path / "another", "HEAD")
    assert built == [(store, tmp_path / "another", another)]


def test_a_build_that_was_cut_does_not_stop_the_next_one(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The evaluator was killed there, and nobody removed the checkout that it was made from."""
    store, checkout = tmp_path / "store", tmp_path / "checkout"
    commit = repository(checkout)("Main.java")
    left = store / f"source-{commit[:12]}"
    git(checkout, "worktree", "add", "--detach", str(left), commit)
    (left / "half-of-a.jar").touch()
    # Git says this until the whole checkout is there.
    (checkout / ".git" / "worktrees" / left.name / "locked").write_text("initializing")

    run, built, tied_to_us = products._run, [], []

    def only_git(command: Sequence[str], folder: Path, *, tied: bool = False) -> str:
        if tied:
            tied_to_us.append(Path(command[0]).name)
        return run(command, folder) if command[0] == "git" else ""

    def add(_: Path, source: Path, *, clean: bool) -> None:
        built.append((clean, {path.name for path in source.iterdir()}))

    monkeypatch.setattr(products, "_run", only_git)
    monkeypatch.setattr(Product, "add", add)
    Product.build(store, checkout, commit)
    assert built == [(True, {".git", "Main.java"})]
    assert tied_to_us == ["git", "uv", "package.sh"]
    assert not left.exists()


@pytest.mark.zones
def test_a_build_ends_with_its_evaluator(tmp_path: Path) -> None:
    """And so does what it started. The next one makes the same package in the same place."""
    build = "(while sleep 0.01; do echo more >> written; done) & wait"
    code = (
        "import sys; from pathlib import Path; from docgen_eval.product import _run;"
        "_run(['sh', '-c', sys.argv[1]], Path(sys.argv[2]), tied=True)"
    )
    command = [sys.executable, "-c", code, build, str(tmp_path)]
    written = tmp_path / "written"
    with subprocess.Popen(command, cwd=Path(__file__).parents[1]) as evaluator:
        try:
            wait_for(lambda: written.exists() or evaluator.poll() is not None)
            assert evaluator.poll() is None
        finally:
            evaluator.kill()

    def nobody_writes() -> bool:
        size = written.stat().st_size
        time.sleep(0.3)
        return written.stat().st_size == size

    wait_for(nobody_writes)


def test_two_commits_that_begin_alike_are_not_the_same_product(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The folder of a product has the beginning of its commit, and the rest is inside."""
    store, checkout = tmp_path / "store", tmp_path / "checkout"
    commit = repository(checkout)("Main.java")
    another = commit[:12] + "f" * 28
    (store / "partial" / "package").mkdir(parents=True)
    digest = tree_sha256(scan(store / "partial" / "package"))
    origin = Origin(another, True, "0.1.0", "1.7", {}, digest)
    (store / "partial" / "product.json").write_text(json.dumps(asdict(origin)))
    folder = (store / "partial").rename(store / f"{commit[:12]}-{digest[:12]}")
    assert Product.load(folder).id == another

    built = []
    monkeypatch.setattr(Product, "build", lambda *arguments: built.append(arguments))
    Product.of(store, checkout, "HEAD")
    assert built == [(store, checkout, commit)]

    # Nor does it take the place of the one that is there.
    (checkout / IMAGE / "bin").mkdir(parents=True)
    (checkout / IMAGE / "bin" / "docgen-cli").touch()
    about = json.dumps({"engine": "0.1.0", "contract": "1.7", "prompts": {}})
    monkeypatch.setattr(products, "_check_origin", lambda *_: None)
    monkeypatch.setattr(products, "_run", lambda command, *_: about if "-c" in command else commit)
    monkeypatch.setattr(products, "tree_sha256", lambda _: digest)
    with pytest.raises(ProductError, match="another product has this name"):
        Product.add(store, checkout, clean=True)


def test_a_package_that_no_commit_has_is_called_by_its_bytes() -> None:
    made = Origin("a" * 40, False, "0.1.0", "1.7", {}, "b" * 64)
    names = {
        Product(Path(), origin).id
        for origin in (
            made,
            replace(made, clean=True),
            replace(made, package_sha256="b" * 12 + "c" * 52),
        )
    }
    assert len(names) == 3


def test_a_jar_of_another_checkout_is_noticed(tmp_path: Path) -> None:
    app = tmp_path / IMAGE / "lib" / "app"
    for folder in (app / "engine", tmp_path / ENGINE):
        folder.mkdir(parents=True)
        (folder / "docgen-engine").write_text("engine")
    for module in MODULES:
        (tmp_path / module / "target").mkdir(parents=True, exist_ok=True)
        (tmp_path / module / "target" / f"{module}-0.1.0.jar").write_text(module)
        (app / f"{module}-0.1.0.jar").write_text(module)
    _check_origin(tmp_path / IMAGE, tmp_path)

    (app / "docgen-backend-0.1.0.jar").write_text("from another build")
    with pytest.raises(ProductError, match="docgen-backend"):
        _check_origin(tmp_path / IMAGE, tmp_path)
    (app / "docgen-backend-0.1.0.jar").write_text("docgen-backend")
    (app / "engine" / "docgen-engine").write_text("another engine")
    with pytest.raises(ProductError, match="engine"):
        _check_origin(tmp_path / IMAGE, tmp_path)


def test_the_format_is_asked_before_the_command_that_is_declared() -> None:
    declared = ("project", "command", "add", "tests", "--", "python3", "-o", "x")
    assert _with_json(declared) == [
        *("project", "command", "add", "tests"),
        "--output=json",
        *("--", "python3", "-o", "x"),
    ]
    assert _with_json(("status",)) == ["status", "--output=json"]


def test_the_error_is_found_after_the_progress() -> None:
    error = {"error": {"code": "NOT_FOUND", "message": "No.", "hint": None, "exitCode": 3}}
    text = "Picked up JAVA_TOOL_OPTIONS: -Dx\nStarting the engine...\n" + json.dumps(
        error, indent=2
    )
    assert _error(text.encode()) == error["error"]
    assert _error(json.dumps(error).encode()) == error["error"]
    assert _error(b"Something broke {") is None
    assert _error(b"") is None


def test_the_name_of_a_command_has_none_of_its_values() -> None:
    assert _name(("plan", "Faça o que peço", "--project", "x")) == ["plan"]
    assert _name(("operation", "approve", "4f0c8a1e", "1")) == ["operation", "approve"]
