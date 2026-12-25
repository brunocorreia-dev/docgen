"""What tells one configuration from another (plan, sections 4 and 6.4).

The facts of a session say all of it. The name of a configuration in the record is made from them,
and so are the groups of a report, so there is only one answer to whether two results were made the
same way. A short hash is only to show, and never the reason to put results together.
"""

import re
from collections.abc import Collection, Mapping
from dataclasses import dataclass
from typing import Any, Literal, Self

from docgen_eval.product import name_of

DIGITS = 12
"""Of a hash, when it is shown. If two of them begin alike, as many as tell them apart."""

NAME = re.compile(
    r"(?P<model>\S+)@(?P<digest>[0-9a-f]{64}) (?P<line>observed|controlled)"
    r"(?P<disabled> without reasoning)? window (?P<window>\d+)"
    r" (?P<product>[0-9a-f]{40}(-[0-9a-f]{64})?)"
)


@dataclass(frozen=True)
class Identity:
    """The DocGen, the model, its parameters and the line of the baseline. The machine is not here,
    because the rates go together in any processor, and neither is what was only observed, as
    whether a seed repeats. What a record does not say is None, and is not made up."""

    model: str
    digest: str | None
    product: str | None
    controlled: bool
    reasoning_disabled: bool | None
    window: int | None

    @classmethod
    def of(cls, facts: Mapping[str, Any]) -> Self:
        model, inference, product = facts["model"], facts["inference"], facts["product"]
        whole = "commit" in product
        return cls(
            model=model["name"],
            digest=model.get("digest"),
            product=(
                name_of(product["commit"], product["package_sha256"], clean=product["clean"])
                if whole
                else product.get("id")
            ),
            controlled=inference["controlled"],
            reasoning_disabled=inference.get("reasoningDisabled"),
            window=inference.get("contextWindowAsked"),
        )

    @classmethod
    def read(cls, name: str) -> Self | None:
        """From the name alone, for an execution that ended before it had facts. An old name is
        shorter and does not say all of it, so it gives nothing."""
        found = NAME.fullmatch(name)
        return found and cls(
            model=found["model"],
            digest=found["digest"],
            product=found["product"],
            controlled=found["line"] == "controlled",
            reasoning_disabled=bool(found["disabled"]),
            window=int(found["window"]),
        )

    def __str__(self) -> str:
        """How the record calls it."""
        line = "controlled" if self.controlled else "observed"
        disabled = " without reasoning" if self.reasoning_disabled else ""
        model, product = f"{self.model}@{self.digest or 'unknown'}", self.product or "unknown"
        return f"{model} {line}{disabled} window {self.window or 'unknown'} {product}"


type Way = Literal["cpu", "gpu", "both"]


def way_of(end: Mapping[str, Any]) -> Way | None:
    """Where Ollama put the model of an execution, or None if it was not loaded. The results of a
    configuration in one way do not count together with the ones in another (plan, 9.1)."""
    load = end.get("load")
    if not load:
        return None
    if not load["video_bytes"]:
        return "cpu"
    return "gpu" if load["video_bytes"] >= load["bytes"] else "both"


def shortened(names: Collection[str]) -> dict[str, str]:
    """Each hash with as few digits as tell it from the others."""
    digits = DIGITS
    while True:
        short = {name: "-".join(part[:digits] for part in name.split("-")) for name in names}
        if len(set(short.values())) == len(short):
            return short
        digits += 1
