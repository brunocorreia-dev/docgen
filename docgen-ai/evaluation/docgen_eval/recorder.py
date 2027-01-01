"""The engine of DocGen, with a copy of what its agents are asked (plan, section 4).

DocGen starts it in the place of its engine (``DOCGEN_ENGINE_COMMAND``). It is the same code, and
all it adds is to keep the body of the requests to the agents. It never keeps a header, nor the
first line that DocGen writes to it, which is where the token is.
"""

import sys
from pathlib import Path
from typing import Any

AGENTS = "/v1/agents/"


class Recorder:
    """A layer around the engine that listens to the bodies and changes nothing."""

    def __init__(self, engine: Any, folder: Path) -> None:
        self._engine = engine
        self._folder = folder
        self._requests = 0

    async def __call__(self, scope: Any, receive: Any, send: Any) -> None:
        if scope["type"] != "http" or not scope["path"].startswith(AGENTS):
            await self._engine(scope, receive, send)
            return
        self._requests += 1
        agent = scope["path"].removeprefix(AGENTS).partition("/")[0]
        file = self._folder / f"{self._requests:04d}.{agent}.json"
        body = bytearray()

        async def listen() -> Any:
            message = await receive()
            if message["type"] == "http.request":
                body.extend(message.get("body", b""))
                if not message.get("more_body", False):
                    file.write_bytes(body)
            return message

        await self._engine(scope, listen, send)


def main() -> int:
    sources, packages, folder = sys.argv[1:4]
    sys.path[:0] = [sources, packages]
    from docgen_ai import runtime

    create = vars(runtime)["create_app"]
    vars(runtime)["create_app"] = lambda **options: Recorder(create(**options), Path(folder))
    runtime.ignore_terminal_interrupt()
    return runtime.main(argv=[])


if __name__ == "__main__":
    raise SystemExit(main())
