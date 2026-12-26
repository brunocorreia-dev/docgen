"""The engine of the product alone, to ask it for one step (plan, section 4)."""

import contextlib
import json
import shutil
import uuid
from collections.abc import Mapping
from pathlib import Path
from types import TracebackType
from typing import Any, Self

from docgen_eval.docgen import PRODUCT
from docgen_eval.execution import Conditions, product_spec
from docgen_eval.journal import private_folder
from docgen_eval.relay import Control, Relay, RelaySettings
from docgen_eval.zone import PROGRAMS, Area, Bind, Zone, copy_for_a_zone

ENGINE = f"{PRODUCT}/lib/app/engine/docgen-engine"
SCRIPT = "/ask_engine.py"


class EngineError(Exception):
    """The engine did not answer as it always does."""


class EngineRoom:
    """A zone with the engine and the relay, and nothing else of DocGen."""

    def __init__(
        self,
        conditions: Conditions,
        folder: Path,
        control: Control | None = None,
        secrets: Mapping[str, str] | None = None,
    ) -> None:
        self.conditions = conditions
        self.folder = private_folder(folder)
        self._settings = RelaySettings(
            model=conditions.model,
            prompts=conditions.product.prompts,
            control=control,
            secrets=secrets or {},
        )
        self.seconds = 0.0
        """Time the engine had to work."""
        self._stack = contextlib.ExitStack()

    def __enter__(self) -> Self:
        with contextlib.ExitStack() as stack:
            place = self.folder / "place"
            place.mkdir()
            stack.callback(shutil.rmtree, place)
            area = stack.enter_context(Area(place / "area", self.conditions.bounds.disk))
            for name in ("home", "temporary"):
                area.folder_for(name, self.conditions.uid)
            (place / "relay").mkdir()
            socket, calls = place / "relay" / "relay.sock", self.folder / "calls"
            self.relay = stack.enter_context(
                Relay(self._settings, socket, self.conditions.ollama, calls)
            )
            script = copy_for_a_zone(Path(__file__).with_name("ask_engine.py"), place)
            binds = (Bind(script, SCRIPT),)
            spec = product_spec(self.conditions, area.folder, place / "relay", binds)
            self.zone = stack.enter_context(Zone(spec))
            self._stack = stack.pop_all()
        return self

    def __exit__(
        self,
        kind: type[BaseException] | None,
        error: BaseException | None,
        trace: TracebackType | None,
    ) -> None:
        self._stack.__exit__(kind, error, trace)

    def close(self) -> None:
        """From here on nothing runs, so what was recorded is what stays."""
        self.zone.stop()
        self.relay.stop()

    def ask(self, agent: str, request: Mapping[str, Any], timeout: float) -> Mapping[str, Any]:
        """The last event of the engine for a request. Empty if the time ended before it."""
        body = {**request, "operation_id": str(uuid.uuid4()), "model": self.conditions.model}
        result = self.zone.run(
            [f"{PROGRAMS}/python3", "-I", SCRIPT, agent, ENGINE],
            stdin=json.dumps(body).encode(),
            timeout=timeout,
        )
        self.seconds += result.seconds
        if result.code is None:
            return {}
        try:
            event = json.loads(result.output)
        except ValueError:
            event = None
        if not isinstance(event, dict) or event.get("type") not in ("result", "error"):
            raise EngineError(f"the engine did not answer the step of the {agent}")
        return event
