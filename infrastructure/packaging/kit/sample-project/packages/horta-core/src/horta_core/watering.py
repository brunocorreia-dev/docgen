"""When a bed needs water: RF-02 and RF-03 of docs/requisitos.md."""

from dataclasses import dataclass, replace
from datetime import date, timedelta

from horta_core.beds import Bed


@dataclass(frozen=True)
class Rules:
    """What each garden sets in config/horta.toml."""

    enough_rain_mm: float


def needs_water(bed: Bed, today: date, rain_mm: float, rules: Rules) -> bool:
    """Whether the bed is watered today. Enough rain replaces the watering."""
    if rain_mm > rules.enough_rain_mm:
        return False
    return (today - bed.last_watered).days >= bed.interval_days


def to_water(beds: list[Bed], today: date, rain_mm: float, rules: Rules) -> list[Bed]:
    """The beds that need water today, in the order of the file."""
    return [bed for bed in beds if needs_water(bed, today, rain_mm, rules)]


def week(beds: list[Bed], first_day: date, rules: Rules) -> dict[date, list[Bed]]:
    """The beds to water in each of the next seven days, if it does not rain."""
    plan: dict[date, list[Bed]] = {}
    current = list(beds)
    for offset in range(7):
        day = first_day + timedelta(days=offset)
        plan[day] = to_water(current, day, 0, rules)
        current = [replace(bed, last_watered=day) if bed in plan[day] else bed for bed in current]
    return plan
