"""The package under evaluation is the one of its commit, and its answers are read correctly."""

import json
import os
from dataclasses import asdict
from pathlib import Path

import pytest
from docgen_eval.docgen import _error, _name, _with_json
from docgen_eval.manifest import scan, tree_sha256
from docgen_eval.product import ENGINE, IMAGE, MODULES, Origin, Product, ProductError, _check_origin


def test_the_package_knows_where_it_came_from(product: Product) -> None:
    origin = product.origin
    assert len(origin.commit) == 40
    assert origin.clean is False  # the package of a working folder is never published
    assert (product.package / "bin" / "docgen-cli").is_file()
    assert {"planner-step-v1", "executor-step-v1"} <= set(origin.prompts)
    assert set(product.prompts) == set(origin.prompts.values())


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
