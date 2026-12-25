"""What is the same for all the executions of a configuration in a session (plan, section 7.6).

It is long and many executions share it, so it has a record of its own. Each execution says which
line of it is the one that holds for it. Everything here can be published.
"""

import json
from collections.abc import Mapping
from datetime import UTC, datetime
from typing import Any

from docgen_eval.journal import Journal
from docgen_eval.manifest import digest


class Facts:
    def __init__(self, journal: Journal) -> None:
        self._journal = journal
        self._known: dict[str, dict[str, Any]] = {line["id"]: line["facts"] for line in journal}

    def add(self, facts: Mapping[str, Any]) -> str:
        """The name of these facts. The same ones are written once."""
        name = digest(facts)[:12]
        if name not in self._known:
            at = datetime.now(UTC).isoformat(timespec="milliseconds")
            self._journal.append({"id": name, "at": at, "facts": facts})
            self._known[name] = json.loads(json.dumps(facts))
        return name

    def __getitem__(self, name: str) -> dict[str, Any]:
        return self._known[name]

    def __contains__(self, name: object) -> bool:
        return name in self._known
