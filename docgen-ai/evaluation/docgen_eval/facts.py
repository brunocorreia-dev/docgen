"""What is the same for all the executions of a configuration in a session (plan, section 7.6).

It is long and many executions share it, so it has a record of its own. Each execution says which
line of it is the one that holds for it. Everything here can be published.
"""

import json
from collections import Counter
from collections.abc import Iterable, Iterator, Mapping
from datetime import UTC, datetime
from typing import Any, Literal

from docgen_eval.evaluation import Attempt, Executions, Key, confirmed
from docgen_eval.journal import Journal, JournalError
from docgen_eval.manifest import digest

Nature = Literal["real", "simulated", "unknown"]
"""Of the model that an attempt had. What is unknown is treated as real, and never the other way."""


class Facts:
    def __init__(self, journal: Journal) -> None:
        self._journal = journal
        self._known: dict[str, dict[str, Any]] = {}
        for number, line in journal.lines():
            if self._known.setdefault(line["id"], line["facts"]) != line["facts"]:
                raise JournalError(
                    f"{journal.path.name}, line {number}: other facts already have the same name"
                )

    def add(self, facts: Mapping[str, Any]) -> str:
        """The name of these facts. The same ones are written once."""
        name = digest(facts)
        if name not in self._known:
            at = datetime.now(UTC).isoformat(timespec="milliseconds")
            self._journal.append({"id": name, "at": at, "facts": facts})
            self._known[name] = json.loads(json.dumps(facts))
        return name

    def __getitem__(self, name: str) -> dict[str, Any]:
        return self._known[name]

    def __contains__(self, name: object) -> bool:
        return name in self._known

    def of(self, end: Mapping[str, Any]) -> dict[str, Any]:
        """The ones that hold for a result. Without them nobody knows what it is a result of."""
        if end.get("facts") not in self:
            raise JournalError(f"{self._journal.path.name}: it lost the facts of a result")
        return self[end["facts"]]

    def processor(self, end: Mapping[str, Any]) -> str:
        """Where the execution of a result ran."""
        return str(self.of(end)["machine"]["processor"])

    def counts(self, end: Mapping[str, Any]) -> bool:
        """Whether a result says something of a model. An old one does not say which model
        answered. Of those only what was simulated is known: nobody pulls such a model again."""
        return confirmed(end) or (self.of(end).get("provider") or {}).get("simulated") is True

    # ---------- which model it was ----------

    def nature(self, attempt: Attempt) -> Nature:
        """By what the record says of an attempt since it began or, in an old one, since it ended.

        Only the facts can say that a model was simulated. If they are not here, or if the
        attempt says otherwise, nobody makes that up.
        """
        said = attempt.exposure
        name = said.facts if said else str(attempt.end.get("facts"))
        provider = (self[name].get("provider") or {}) if name in self else {}
        if provider.get("simulated") is False or (said and not said.simulated):
            return "real"
        return "simulated" if provider.get("simulated") is True else "unknown"

    def of_real_models(self, executions: Executions) -> Iterator[tuple[Key, Attempt]]:
        """All that a real model had, or that nobody can say that it did not: with a result or
        without one, running, cut with the evaluator, invalid or taken back. What was seen stays
        seen (plan, 5.3)."""
        for key, attempt in executions.all():
            if self.nature(attempt) != "simulated":
                yield key, attempt

    def explained(self, had: Iterable[tuple[Key, Attempt]]) -> str:
        """How many of these are of each kind, for a person to know what to look for."""
        found = Counter(self.nature(attempt) for _, attempt in had)
        said = []
        if real := found["real"]:
            said.append(f"executions with a real model: {real}")
        if unknown := found["unknown"]:
            said.append(
                f"executions whose model nobody knows: {unknown}, and they count as real unless "
                f"{self._journal.path.name} says that it was simulated"
            )
        return "; ".join(said)
