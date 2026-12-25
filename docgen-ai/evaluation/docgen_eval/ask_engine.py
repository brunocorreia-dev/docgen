"""Asks the engine for one step of an agent, in the place of the Java application.

It runs inside the zone of a step, with the engine as its argument, the agent, and the request in
the standard input. It writes the last event of the answer, which is the result or the error.
"""

import http.client
import json
import secrets
import subprocess
import sys
from typing import Any

HOST = "127.0.0.1"
OLLAMA = "http://127.0.0.1:11434"


def ask(port: int, token: str, agent: str, body: bytes) -> bytes:
    route = f"/v1/agents/{agent}/{'notes' if agent == 'memory' else 'step'}"
    headers = {
        "Authorization": f"Bearer {token}",
        "Content-Type": "application/json",
        "Accept": "application/x-ndjson",
    }
    connection = http.client.HTTPConnection(HOST, port)
    connection.request("POST", route, body, headers)
    last = b""
    # One event by line. The ones before the last only say that the engine is at work.
    for line in connection.getresponse():
        last = line.strip() or last
    return last


def main() -> int:
    agent, *engine = sys.argv[1:]
    token = secrets.token_hex(32)
    process: Any  # Its pipes are always there.
    with subprocess.Popen(  # noqa: S603 - the engine of the product, given by the evaluator
        engine, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL
    ) as process:
        process.stdin.write(json.dumps({"token": token, "ollama_url": OLLAMA}).encode() + b"\n")
        process.stdin.flush()
        port = json.loads(process.stdout.readline())["port"]
        answer = ask(port, token, agent, sys.stdin.buffer.read())
        process.stdin.close()  # It ends with the one who started it.
    sys.stdout.buffer.write(answer)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
