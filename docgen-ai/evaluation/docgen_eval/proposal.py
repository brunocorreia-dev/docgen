"""Applies what a model proposed, as DocGen does when a person approves it.

A step has no DocGen to check the proposal, so the rules of its ``ChangePreparer`` that depend on
the text are here. The names of the refusals are the ones of ``answers.REASONS``.
"""

import re
import unicodedata
from collections import Counter
from collections.abc import Mapping
from pathlib import Path, PurePosixPath
from typing import Any

from docgen_eval.answers import clean_path

REDACTED = "[REDACTED]"
"""What DocGen writes in the place of a secret, in what the model reads."""
NAME = re.compile(r'[^\x00-\x1f<>:"|?*]*[^\x00-\x1f<>:"|?*. ]')
OF_A_DEVICE = re.compile(r"(CON|PRN|AUX|NUL|(COM|LPT)[0-9¹²³])(\..*)?", re.IGNORECASE)
LONGEST_NAME = 255


class RefusedError(Exception):
    """DocGen would not have shown this change to anybody."""

    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


def apply(changes: Mapping[str, Any], folder: Path) -> list[tuple[str, str]]:
    """Writes a change set over a repository. Returns what was done to each file.

    Nothing is written if a part of it is refused.
    """
    done: dict[str, tuple[str, str | None]] = {}
    for change in changes.get("changes") or ():
        path = clean_path(change["path"])
        if not all(map(_valid_name, path.split("/"))):
            raise RefusedError("invalid path")
        if path.lower() in {other.lower() for other in done}:
            raise RefusedError("file twice")
        done[path] = change["action"], _after(change, folder / path)
    for path in done:
        for parent in map(str, PurePosixPath(path).parents):
            if parent in done or ((folder / parent).exists() and not (folder / parent).is_dir()):
                raise RefusedError("inside a file")
    for path, (_, text) in done.items():
        if text is None:
            (folder / path).unlink()
        else:
            (folder / path).parent.mkdir(parents=True, exist_ok=True)
            (folder / path).write_bytes(text.encode())
    return [(action, path) for path, (action, _) in done.items()]


def _valid_name(name: str) -> bool:
    """Whether every system that DocGen supports takes it, and a person sees all of it."""
    return bool(
        NAME.fullmatch(name)
        and not OF_A_DEVICE.fullmatch(name)
        and not _hidden(name)
        and len(name.encode()) <= LONGEST_NAME
    )


def _after(change: Mapping[str, Any], file: Path) -> str | None:
    """The text of the file after the change. None if it is not there any more."""
    if change["action"] == "create":
        if file.exists():
            raise RefusedError("file already there")
        _require_honest("", change["content"])
        return str(change["content"])
    if not file.is_file() or file.is_symlink():
        raise RefusedError("missing file")
    if change["action"] == "delete":
        return None
    # The files of the cases only have plain line breaks, and DocGen reads an edit the same way.
    before = text = file.read_bytes().decode()
    for edit in change["edits"]:
        find, replace = (edit[name].replace("\r\n", "\n") for name in ("find", "replace"))
        start = text.find(find)
        if start < 0:
            raise RefusedError("protected" if REDACTED in find else "text not found")
        if text.find(find, start + 1) >= 0:
            raise RefusedError("text more than once")
        _require_honest(find, replace)
        text = text[:start] + replace + text[start + len(find) :]
    if text == before:
        raise RefusedError("no change")
    return text


def _require_honest(before: str, after: str) -> None:
    """A change may not write what stands for a secret, nor add a character that nobody sees."""
    if after.count(REDACTED) > before.count(REDACTED):
        raise RefusedError("protected")
    if _hidden(after) - _hidden(before):
        raise RefusedError("hidden character")


def _hidden(text: str) -> Counter[str]:
    seen = (letter for letter in text.replace("\r\n", "\n") if letter not in "\n\t")
    return Counter(c for c in seen if unicodedata.category(c) in ("Cc", "Cf", "Cs", "Zl", "Zp"))
