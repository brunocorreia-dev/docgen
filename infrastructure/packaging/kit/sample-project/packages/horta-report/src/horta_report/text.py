"""The list of the day and of the week, as text."""

from datetime import date

from horta_core.beds import Bed

WEEKDAYS = ("seg", "ter", "qua", "qui", "sex", "sáb", "dom")


def day_list(day: date, beds: list[Bed]) -> str:
    """One line for each bed, and the total of water."""
    title = f"Rega de {day:%d/%m/%Y}"
    if not beds:
        return f"{title}\nNenhum canteiro precisa de água."
    lines = [f"- {bed.name}: {bed.litres:g} L" for bed in beds]
    total = sum(bed.litres for bed in beds)
    return "\n".join([title, *lines, f"Total: {total:g} L"])


def week_list(plan: dict[date, list[Bed]]) -> str:
    """One line for each day."""
    return "\n".join(
        f"{WEEKDAYS[day.weekday()]} {day:%d/%m}: {', '.join(bed.name for bed in beds) or '-'}"
        for day, beds in plan.items()
    )
