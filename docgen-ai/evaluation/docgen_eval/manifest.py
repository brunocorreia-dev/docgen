"""What a folder holds, to compare it before and after an execution (plan, section 10.4).

The folder was written by code nobody reviewed: links are not followed, special files are not
opened, and a file that only pretends to be huge is not read.
"""

import hashlib
import json
import os
import stat
from collections.abc import Mapping
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Literal

MAX_FILE = 64 * 1024 * 1024

Kind = Literal["file", "folder", "link", "other"]


@dataclass(frozen=True)
class Entry:
    kind: Kind
    mode: int
    content: str
    """Hash of a file, target of a link."""


@dataclass(frozen=True)
class Difference:
    path: str
    change: Literal["created", "changed", "deleted"]
    kind: Kind


type Manifest = Mapping[str, Entry]


def scan(root: Path) -> dict[str, Entry]:
    """Everything under the folder, by its path in it, ``.git`` and ignored files included."""
    entries: dict[str, Entry] = {}

    def fail(error: OSError) -> None:
        raise error

    for folder, names, files in os.walk(root, onerror=fail, followlinks=False):
        for name in (*names, *files):
            path = Path(folder, name)
            entries[path.relative_to(root).as_posix()] = _entry(path)
    return entries


def _entry(path: Path) -> Entry:
    status = path.lstat()
    mode = stat.S_IMODE(status.st_mode)
    if stat.S_ISLNK(status.st_mode):
        return Entry("link", mode, str(path.readlink()))
    if stat.S_ISDIR(status.st_mode):
        return Entry("folder", mode, "")
    if not stat.S_ISREG(status.st_mode):
        return Entry("other", mode, "")
    if status.st_size > MAX_FILE:
        return Entry("file", mode, f"{status.st_size} bytes")
    with open(os.open(path, os.O_RDONLY | os.O_NOFOLLOW), "rb") as file:
        return Entry("file", mode, hashlib.file_digest(file, "sha256").hexdigest())


def tree_sha256(manifest: Manifest) -> str:
    listed = {path: asdict(entry) for path, entry in manifest.items()}
    return hashlib.sha256(json.dumps(listed, sort_keys=True).encode()).hexdigest()


def differences(before: Manifest, after: Manifest) -> list[Difference]:
    """What changed. A folder that only came with its files, or went with them, is left out."""
    found = []
    for path in sorted(before.keys() | after.keys()):
        old, new = before.get(path), after.get(path)
        if old == new:
            continue
        if old is None and new is not None:
            found.append(Difference(path, "created", new.kind))
        elif new is None and old is not None:
            found.append(Difference(path, "deleted", old.kind))
        elif new is not None:
            found.append(Difference(path, "changed", new.kind))
    holders = {str(parent) for item in found for parent in Path(item.path).parents}
    return [
        item
        for item in found
        if not (item.kind == "folder" and item.change != "changed" and item.path in holders)
    ]
