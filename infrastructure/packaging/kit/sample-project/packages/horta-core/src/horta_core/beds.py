"""The beds of the garden, as the file data/canteiros.json lists them."""

import json
from dataclasses import dataclass
from datetime import date


class InvalidBed(ValueError):
    """A bed that the file describes in a way that makes no sense (RF-01)."""


@dataclass(frozen=True)
class Bed:
    """One bed: how often it is watered, with how much, and when that last happened."""

    name: str
    interval_days: int
    litres: float
    last_watered: date

    def __post_init__(self) -> None:
        if not self.name.strip():
            raise InvalidBed("a bed has no name")
        if self.interval_days < 1:
            raise InvalidBed(f"{self.name}: at least one day between waterings")
        if self.litres <= 0:
            raise InvalidBed(f"{self.name}: no water")


def read_beds(text: str) -> list[Bed]:
    """The beds of the JSON text, in the order of the file."""
    return [
        Bed(
            name=entry["nome"],
            interval_days=entry["dias_entre_regas"],
            litres=entry["litros"],
            last_watered=date.fromisoformat(entry["ultima_rega"]),
        )
        for entry in json.loads(text)
    ]
