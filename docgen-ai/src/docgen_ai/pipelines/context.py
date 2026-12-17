"""Fitting a context package into a model's context window.

Token counts are an approximation (characters / 4, rounded up) used only to decide how to split
the context; the model's own tokenizer is not available to the engine. Budgets keep a margin for
the prompt, the answer and the error of the approximation.
"""

import math
import secrets
from collections.abc import Sequence
from dataclasses import dataclass

from docgen_ai.contract import ContextFile

CHARS_PER_TOKEN = 4
# Part of the window kept for the system prompt, the instructions and the answer.
MIN_RESERVED_TOKENS = 1024
RESERVED_SHARE = 0.35


def estimate_tokens(text: str) -> int:
    return math.ceil(len(text) / CHARS_PER_TOKEN)


def input_budget(context_window: int) -> int:
    """Tokens of file content (or summaries) one call may carry."""
    reserved = max(MIN_RESERVED_TOKENS, int(context_window * RESERVED_SHARE))
    return max(context_window - reserved, 256)


def as_data_line(text: str) -> str:
    """Untrusted text quoted on one line of a prompt: it cannot start a line or close the quote."""
    return "".join(" " if not ch.isprintable() else ch for ch in text).replace('"', "'")


def new_marker() -> str:
    """Random boundary marker for one request: a file cannot close a block it cannot predict."""
    return secrets.token_hex(6)


@dataclass(frozen=True)
class Piece:
    """A file, or a part of a file that is too large for one call."""

    path: str
    content: str
    part: int = 1
    parts: int = 1
    redactions: int = 0

    def render(self, marker: str) -> str:
        # A path is repository data too: it must not end the header line or forge a quote.
        path = as_data_line(self.path)
        label = f" part={self.part}/{self.parts}" if self.parts > 1 else ""
        note = f" redacted_values={self.redactions}" if self.redactions else ""
        content = self.content.replace(f"<<<END {marker}>>>", "<<<END (removed)>>>")
        return f'<<<FILE {marker} path="{path}"{label}{note}>>>\n{content}\n<<<END {marker}>>>'

    def tokens(self) -> int:
        # The boundary lines add a few tokens per piece.
        return estimate_tokens(self.content) + estimate_tokens(self.path) + 12


def pieces(files: Sequence[ContextFile], max_tokens: int) -> list[Piece]:
    """Files as pieces no larger than ``max_tokens``; large files are cut at line ends."""
    result: list[Piece] = []
    max_chars = max(max_tokens * CHARS_PER_TOKEN - 200, 200)
    for file in files:
        if len(file.content) <= max_chars:
            result.append(Piece(file.path, file.content, redactions=file.redactions))
            continue
        parts = _split(file.content, max_chars)
        result.extend(
            Piece(file.path, part, index, len(parts), file.redactions)
            for index, part in enumerate(parts, start=1)
        )
    return result


def _split(text: str, max_chars: int) -> list[str]:
    parts: list[str] = []
    start = 0
    while start < len(text):
        end = min(start + max_chars, len(text))
        if end < len(text):
            newline = text.rfind("\n", start, end)
            if newline > start:
                end = newline + 1
        parts.append(text[start:end])
        start = end
    return parts


def group(items: Sequence[Piece], budget: int) -> list[list[Piece]]:
    """Consecutive pieces grouped so that each group fits ``budget`` tokens."""
    groups: list[list[Piece]] = []
    current: list[Piece] = []
    used = 0
    for item in items:
        size = item.tokens()
        if current and used + size > budget:
            groups.append(current)
            current, used = [], 0
        current.append(item)
        used += size
    if current:
        groups.append(current)
    return groups


def render(items: Sequence[Piece], marker: str) -> str:
    return "\n\n".join(item.render(marker) for item in items)


def fits(items: Sequence[Piece], budget: int) -> bool:
    return sum(item.tokens() for item in items) <= budget
