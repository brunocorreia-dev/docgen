"""The routes and models of the engine match the hand-written contract (D-06)."""

import inspect
from typing import Any, Literal, get_args, get_origin

import pytest
import yaml
from pydantic import BaseModel

from docgen_ai import contract
from docgen_ai.api import build_api
from docgen_ai.operations import OperationRegistry
from tests.conftest import CONTRACT_DIR

METHODS = {"get", "post", "put", "patch", "delete"}


def contract_spec() -> dict[str, Any]:
    spec: dict[str, Any] = yaml.safe_load(
        (CONTRACT_DIR / "openapi.yaml").read_text(encoding="utf-8")
    )
    return spec


def operations(spec: dict[str, Any]) -> dict[tuple[str, str], set[str]]:
    return {
        (path, method): set(operation["responses"])
        for path, item in spec["paths"].items()
        for method, operation in item.items()
        if method in METHODS
    }


def test_routes_and_status_codes_match_the_contract() -> None:
    generated = build_api(OperationRegistry(), lambda: None).openapi()

    assert operations(generated) == operations(contract_spec())


def constants(model: type[BaseModel]) -> set[str]:
    """Fields typed as a single literal with a default, such as ``event: Literal["ready"]``."""
    return {
        name
        for name, field in model.model_fields.items()
        if get_origin(field.annotation) is Literal and len(get_args(field.annotation)) == 1
    }


def contract_models() -> list[type[BaseModel]]:
    """Every public Pydantic model of ``docgen_ai.contract``, found by introspection: a model added
    to the contract is checked without anyone remembering to list it here."""
    return sorted(
        (
            value
            for name, value in vars(contract).items()
            if inspect.isclass(value)
            and issubclass(value, contract._Model)
            and value.__module__ == contract.__name__
            and not name.startswith("_")
        ),
        key=lambda model: model.__name__,
    )


def resolved(schema: dict[str, Any], schemas: dict[str, Any]) -> dict[str, Any]:
    """Properties and required fields of a schema, ``allOf`` parts and local ``$ref`` merged."""
    if "$ref" in schema:
        return resolved(schemas[schema["$ref"].rsplit("/", 1)[-1]], schemas)
    merged: dict[str, Any] = {
        "properties": dict(schema.get("properties", {})),
        "required": set(schema.get("required", [])),
        "closed": schema.get("additionalProperties") is False,
    }
    for part in schema.get("allOf", []):
        inner = resolved(part, schemas)
        merged["properties"].update(inner["properties"])
        merged["required"] |= inner["required"]
        merged["closed"] = merged["closed"] or inner["closed"]
    return merged


def test_every_object_schema_of_the_contract_has_a_model() -> None:
    schemas = contract_spec()["components"]["schemas"]
    objects = {name for name, schema in schemas.items() if "properties" in schema}
    # EventBase is the shared part of the four events; the engine models it as the private _Event.
    objects.discard("EventBase")

    assert objects == {model.__name__ for model in contract_models()} - {
        name for name, schema in schemas.items() if "allOf" in schema
    }


@pytest.mark.parametrize("model", contract_models(), ids=lambda model: model.__name__)
def test_model_fields_match_the_contract_schema(model: type[BaseModel]) -> None:
    schemas = contract_spec()["components"]["schemas"]
    assert model.__name__ in schemas, f"{model.__name__} is missing from openapi.yaml"
    expected = resolved(schemas[model.__name__], schemas)
    generated = model.model_json_schema()

    assert set(generated.get("properties", {})) == set(expected["properties"])
    # A constant has a default in Pydantic, so it is optional there but always present on the wire.
    assert set(generated.get("required", [])) | constants(model) == expected["required"]
    assert generated.get("additionalProperties") is False
    if "allOf" not in schemas[model.__name__]:
        assert expected["closed"]
