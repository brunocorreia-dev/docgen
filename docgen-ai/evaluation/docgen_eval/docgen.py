"""DocGen as a person uses it: through its command line, inside the zone of the product.

One ``docgen serve`` stays up during the execution, and every command is its client. That is one
of the two ways a person can work, and the only one in which a command that is stopped does not
stop the agents with it.
"""

import json
from collections.abc import Mapping, Sequence
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from typing import Any

from docgen_eval.zone import Command, Zone

PRODUCT = "/product"
CLI = f"{PRODUCT}/bin/docgen-cli"
START = "/work/start"
"""An empty folder. DocGen is never started inside the repository under evaluation."""

JAVA_OPTIONS = "-Ddocgen.key-vault=none"
"""No entry in the keychain of the machine for each execution."""
CLIENT_OPTIONS = f"{JAVA_OPTIONS} -XX:TieredStopAtLevel=1 -XX:+UseSerialGC"
"""A command lives for a second and only waits for the server. Compiling it as thoroughly as the
server would take twice the processor, which the model needs. The server runs as installed."""

READY_TIMEOUT = 120.0
COMMAND_TIMEOUT = 120.0


class DocGenError(Exception):
    """DocGen did not answer as it always does. The one who asked decides what that means."""


@dataclass(frozen=True)
class Answer:
    command: str
    code: int | None
    """None is a command that ran out of time."""
    document: Any
    error: Mapping[str, Any] | None
    seconds: float

    def expect(self) -> Any:
        """The document of a command that has no reason to fail."""
        if self.code != 0:
            why = self.error["code"] if self.error else "no reason given"
            raise DocGenError(f"docgen {self.command} ended with {self.code}: {why}")
        return self.document


class DocGen:
    def __init__(self, zone: Zone) -> None:
        self._zone = zone
        self._server: Command | None = None

    def start(self) -> dict[str, Any]:
        """Starts the server and returns what it announces: version, contract and address."""
        self._server = self._zone.start([CLI, "serve", "--port", "0", "-o", "json"], cwd=START)
        line = self._server.output.line(READY_TIMEOUT)
        announced = _document(line or b"")
        if not isinstance(announced, dict):
            raise DocGenError("docgen serve did not start")
        return announced

    def running(self) -> bool:
        return self._server is not None and self._server.running()

    def ask(self, *arguments: str, timeout: float = COMMAND_TIMEOUT) -> Answer:
        line = _with_json(arguments)
        result = self._zone.run(
            [CLI, *line],
            cwd=START,
            environment={"JAVA_TOOL_OPTIONS": CLIENT_OPTIONS},
            timeout=timeout,
        )
        return Answer(
            command=" ".join(_name(arguments)),
            code=result.code,
            document=_document(result.output),
            error=_error(result.errors),
            seconds=result.seconds,
        )

    def ask_all(self, *questions: Sequence[str]) -> list[Any]:
        """The documents of commands that do not depend on each other. Each one is a program that
        takes a second to start."""
        with ThreadPoolExecutor() as pool:
            return list(pool.map(lambda question: self.ask(*question).expect(), questions))


def _with_json(arguments: Sequence[str]) -> list[str]:
    """What comes after ``--`` belongs to the command that is being declared."""
    end = arguments.index("--") if "--" in arguments else len(arguments)
    return [*arguments[:end], "--output=json", *arguments[end:]]


def _name(arguments: Sequence[str]) -> list[str]:
    """The words of the command, without its values: ``project command add``."""
    words = []
    for argument in arguments[:3]:
        if not (argument.isascii() and argument.isalpha() and argument.islower()):
            break
        words.append(argument)
    return words


def _document(output: bytes) -> Any:
    try:
        return json.loads(output)
    except ValueError:
        return None


def _error(errors: bytes) -> dict[str, Any] | None:
    """The JSON error is the last thing written, after the lines about the progress."""
    text = errors.decode("utf-8", errors="replace")
    start = text.rfind("\n{") + 1 if not text.startswith("{") else 0
    document = _document(text[start:].encode())
    error = document.get("error") if isinstance(document, dict) else None
    return error if isinstance(error, dict) and isinstance(error.get("code"), str) else None
