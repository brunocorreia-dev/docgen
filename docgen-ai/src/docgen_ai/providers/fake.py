"""Provider that calls no model: it returns the prompt itself, split into tokens."""

import asyncio
import contextlib
import re
from collections.abc import AsyncIterator

NAME = "fake"
_TOKEN = re.compile(r"\S+\s*|\s+")


def split_tokens(text: str) -> list[str]:
    """Words with their trailing whitespace; joining the tokens gives back the text."""
    return _TOKEN.findall(text)


async def stream(text: str, delay_ms: int, cancelled: asyncio.Event) -> AsyncIterator[str]:
    """Yields the tokens of ``text``, waiting ``delay_ms`` before each; stops once cancelled."""
    for token in split_tokens(text):
        if delay_ms:
            with contextlib.suppress(TimeoutError):
                await asyncio.wait_for(cancelled.wait(), delay_ms / 1000)
        if cancelled.is_set():
            return
        yield token
