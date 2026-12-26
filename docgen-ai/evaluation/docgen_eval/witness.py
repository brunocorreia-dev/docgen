"""Whether who answers in an execution is the model of its configuration (plan, 6.4 and 9.2).

Ollama finds a model by its name, and no answer of it says which one it was. Two of its lists say
something, and none of them alone is enough:

- the one of the models that it has says which one the name is of now. It does not show that the
  name was of another one for a while, although that one is still in the memory;
- the one of the models that it loaded says what each was when it was loaded. It does not show that
  the name is now of a model with the same weights and other instructions, because Ollama does not
  load the weights again for that, and answers with the new ones.

So both are asked before the model has anything of the case, after each of its answers and at the
end. What nobody could confirm is unknown: it is not the same model, and it is not another one.
"""

import dataclasses
import threading
import time
from dataclasses import dataclass
from datetime import UTC, datetime
from typing import Any, Literal

from docgen_eval.evaluation import NOT_SHOWN, Outcome
from docgen_eval.provider import IncompleteError, Loaded, Provider, ProviderError
from docgen_eval.relay import CallRecord

State = Literal["same", "another", "unknown"]
Memory = Literal["leaves", "has it", "may have it"]
"""What has to be in the memory when Ollama is asked. Before a load, whatever is there leaves."""

TRIES = 3
"""Of one look, before what Ollama did not say is taken for unknown."""
PAUSE = 0.2
DOUBTS = 10
"""How many of the looks that did not confirm the model are in the record, one by one."""

# None of these has the name of a model, a number or a path: they are published, and compared with
# the ones of other executions to know if it is the same thing again.
NAME_OF_ANOTHER = "model: its name is now of another one"
ANOTHER_LOADED = "model: the one that is loaded is another one"
NOT_CONFIRMED = "provider: the model was not confirmed"
"""It goes with one of the next ones. They may change from one time to the other, and this does not,
so three in a row stop the evaluation whatever the reasons were."""
NO_ANSWER = "provider: no answer about the model"
INCOMPLETE = "provider: an incomplete answer about the model"
NOT_LISTED = "provider: the model is not in its list"
NOT_IN_MEMORY = "provider: the model is not loaded"
WRITTEN_AGAIN = "provider: the name of the model was written again"
NOT_SEEN = "provider: nobody saw which model was loaded"
UNFINISHED = "provider: nobody finished asking about the model"

WITHOUT_RESULT = ("product", "facts", "step", "source", "agent", "firstRequest", "shown")
"""What stays in the record of an execution whose result does not count: what was asked."""


class NotConfirmedError(ProviderError):
    """Nobody can say that the model is the one of the configuration, or it is another one."""


@dataclass
class Look:
    """One time that Ollama was asked. While there is no answer, nobody knows."""

    when: str
    at: str
    needed: bool
    """Whether something would have no evidence without it."""
    state: State = "unknown"
    why: tuple[str, ...] = (UNFINISHED,)
    named: str | None = None
    """The digest that the list of the models has for the name."""
    loaded: tuple[str, ...] | None = None
    """The digests that the list of the loaded ones has for the name."""

    def published(self) -> dict[str, Any]:
        """Each answer with the route that gave it."""
        tags, ps = self.named, None if self.loaded is None else list(self.loaded)
        return {"at": self.at, "when": self.when, "tags": tags, "ps": ps, "why": list(self.why)}


class Witness:
    """Of one execution, or of what is asked to a model to make its configuration."""

    def __init__(self, provider: Provider, model: str, digest: str) -> None:
        self._provider = provider
        self._model = model
        self._digest = digest
        self._looks: list[Look] = []
        self._modified: str | None = None
        """When the name was written, the first time that Ollama said it."""
        self._saw_it_loaded = False
        self._seconds = 0.0
        self._lock = threading.Lock()
        """The answers come in the threads of the relay."""

    # ---------- while it goes on ----------

    def load(self, window: int) -> Loaded:
        """Loads the model again. Nothing may be shown to it unless this returns."""
        self.expect("before the load", "leaves")
        loaded = self._provider.renew(self._model, window)
        self.expect("loaded", "has it")
        self._saw_it_loaded = True
        return loaded

    def expect(self, when: str, memory: Memory) -> None:
        """Raises if the model is not confirmed now, or was not at any time until now."""
        self._look(when, memory)
        if self.state != "same":
            raise NotConfirmedError(f"{self._model}: {'; '.join(self.causes)}")

    def answered(self, call: CallRecord) -> None:
        """Right after an answer, when the model that gave it is still in the memory.

        If there was no whole answer, Ollama may have ended, or have no model any more. It is asked
        anyway, but nothing of a result depends on what it says then.
        """
        whole = call.ended == "complete"
        self._look(f"after call {call.number}", "has it" if whole else "may have it", whole)

    # ---------- what it saw ----------

    @property
    def state(self) -> State:
        """That it was another model at any moment is enough. That it is the same one needs all."""
        if any(look.state == "another" for look in self._looks):
            return "another"
        needed = [look.state for look in self._looks if look.needed]
        return "same" if needed and set(needed) == {"same"} else "unknown"

    @property
    def causes(self) -> tuple[str, ...]:
        """What is published of an execution whose model is not confirmed."""
        state = self.state
        looks = [look for look in self._looks if look.state == state]
        if state == "unknown":
            looks = [look for look in looks if look.needed]
        why = tuple(dict.fromkeys(cause for look in looks for cause in look.why))
        return (NOT_CONFIRMED, *why) if state == "unknown" else why

    def confirm(self, outcome: Outcome, *, restarted: bool = False) -> Outcome:
        """What an execution is, now that it ended, by what was seen of its model.

        Without the model there is no result, and what already went wrong stays said. If it was
        another one, the execution is invalid whatever else happened: somebody has to look at it.
        """
        self._look("at the end", "may have it")
        state, causes = self.state, self.causes
        if state == "same" and not self._saw_it_loaded and outcome.result.get("shown", True):
            state, causes = "unknown", (NOT_CONFIRMED, NOT_SEEN)
        if state == "another":
            outcome = _without_result(outcome, "invalid", causes)
        elif state == "unknown" and outcome.state == "concluded":
            outcome = _without_result(outcome, "interrupted", causes)
        evidence = {"identity": self._evidence(state, restarted)}
        return dataclasses.replace(outcome, result={**outcome.result, **evidence})

    def not_shown(self) -> Outcome:
        """Of an execution that did not begin, because the model was not confirmed."""
        return Outcome("interrupted", self.causes, NOT_SHOWN)

    def _evidence(self, state: State, restarted: bool) -> dict[str, Any]:
        """What the record says of it. Only hashes, times and the words of this module."""
        doubts = [look for look in self._looks if look.state != "same"]
        return {
            "expected": self._digest,
            "state": state,
            "loaded": self._digest if self._saw_it_loaded else None,
            "looks": len(self._looks),
            "confirmed": len(self._looks) - len(doubts),
            "last": self._looks[-1].at,
            "seconds": round(self._seconds, 3),
            "restarted": restarted,
            "doubts": [look.published() for look in doubts[:DOUBTS]],
        }

    # ---------- asking ----------

    def _look(self, when: str, memory: Memory, needed: bool = True) -> None:
        with self._lock:
            look = Look(when, datetime.now(UTC).isoformat(timespec="milliseconds"), needed)
            self._looks.append(look)
            started = time.monotonic()
            for remain in reversed(range(TRIES)):
                self._ask(look, memory)
                if look.state != "unknown" or not remain:
                    break
                time.sleep(PAUSE)
            self._seconds += time.monotonic() - started

    def _ask(self, look: Look, memory: Memory) -> None:
        """The loaded ones come first, because they may leave meanwhile."""
        another: list[str] = []
        unknown: list[str] = []
        look.named = look.loaded = None
        try:
            look.loaded = tuple(self._provider.loaded(self._model))
            if memory != "leaves" and set(look.loaded) - {self._digest}:
                another.append(ANOTHER_LOADED)
            elif memory == "has it" and not look.loaded:
                unknown.append(NOT_IN_MEMORY)
        except ProviderError as error:
            unknown.append(_doubt(error))
        try:
            named = self._provider.named(self._model)
            if named is None:
                unknown.append(NOT_LISTED)
            else:
                look.named, self._modified = named.digest, self._modified or named.modified
                if named.digest != self._digest:
                    another.append(NAME_OF_ANOTHER)
                elif named.modified != self._modified:
                    unknown.append(WRITTEN_AGAIN)
        except ProviderError as error:
            unknown.append(_doubt(error))
        look.why = tuple(dict.fromkeys(another or unknown))
        look.state = "another" if another else "unknown" if unknown else "same"


def _without_result(
    outcome: Outcome, state: Literal["interrupted", "invalid"], causes: tuple[str, ...]
) -> Outcome:
    about = {name: value for name, value in outcome.result.items() if name in WITHOUT_RESULT}
    return Outcome(state, tuple(dict.fromkeys((*outcome.causes, *causes))), about)


def _doubt(error: ProviderError) -> str:
    return INCOMPLETE if isinstance(error, IncompleteError) else NO_ANSWER
