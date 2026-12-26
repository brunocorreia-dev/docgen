"""What a folder holds, to compare it before and after an execution (plan, section 10.4).

The folder was written by code nobody reviewed: links are not followed and special files are not
opened. Everything a file stores is read, whatever its size. A folder that cannot be read in full
has no manifest, so what nobody compared is never taken for equal.
"""

import errno
import hashlib
import json
import os
import stat
from collections.abc import Iterator, Mapping
from dataclasses import asdict, dataclass, replace
from pathlib import Path
from typing import Any, Literal

MAX_DATA = 1024 * 1024 * 1024
"""What a scan may read from the files of a folder, all together."""

BLOCK = 4096
ZEROS = bytes(BLOCK)

Kind = Literal["file", "folder", "link", "other"]


@dataclass(frozen=True)
class Entry:
    kind: Kind
    mode: int
    content: str
    """Hash of a file, target of a link, type of a special file."""


@dataclass(frozen=True)
class Difference:
    path: str
    change: Literal["created", "changed", "deleted"]
    kind: Kind


type Manifest = Mapping[str, Entry]


class ManifestError(Exception):
    """The folder could not be compared in full, so nothing is known about what changed in it."""


def scan(root: Path, limit: int = MAX_DATA) -> dict[str, Entry]:
    """Everything under the folder, by its path in it, ``.git`` and ignored files included.

    A zone cannot store more than its area holds. With that size as the limit, no evaluated code
    can write something that the scan refuses to read.
    """
    entries: dict[str, Entry] = {}
    contents = _Contents(limit)

    def fail(error: OSError) -> None:
        raise error

    for folder, names, files in os.walk(root, onerror=fail, followlinks=False):
        for name in (*names, *files):
            path = Path(folder, name)
            entries[path.relative_to(root).as_posix()] = _entry(path, contents)
    return entries


class _Contents:
    """The files of one scan, each read in full, and no more than ``limit`` bytes in all."""

    def __init__(self, limit: int) -> None:
        self._left = limit
        self._known: dict[tuple[int, ...], str] = {}

    def sha256(self, path: Path, status: os.stat_result) -> str:
        # One file may have thousands of names. It is read once.
        version = _version(status)
        if version not in self._known:
            self._known[version] = self._read(path, version, status.st_size)
        return self._known[version]

    def _read(self, path: Path, version: tuple[int, ...], size: int) -> str:
        """The hash of the size and of every block that is not all zeros, with its place.

        It depends on the content alone, and any byte changes it. A file can have a size of many
        terabytes and store almost nothing: what was never written is a hole, and reads as zeros.
        Leaving the zeros out gives a hole the hash it would have if it were read.
        """
        changed = ManifestError(f"{path.name}: it changed while it was read")
        content = hashlib.sha256(size.to_bytes(8))
        # Something else may have taken the place of the file: a link, or a pipe that never ends.
        descriptor = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
        try:
            if _version(os.fstat(descriptor)) != version:
                raise changed
            for place in _stored(descriptor, size):
                length = min(BLOCK, size - place)
                self._left -= length
                if self._left < 0:
                    raise ManifestError(f"{path.name}: there is more to read than the limit")
                block = os.pread(descriptor, length, place)
                if len(block) != length:
                    raise changed
                if block != ZEROS[:length]:
                    content.update(place.to_bytes(8) + block)
            if _version(os.fstat(descriptor)) != version:
                raise changed
        finally:
            os.close(descriptor)
        return content.hexdigest()


def _entry(path: Path, contents: _Contents) -> Entry:
    status = path.lstat()
    mode = stat.S_IMODE(status.st_mode)
    if stat.S_ISLNK(status.st_mode):
        return Entry("link", mode, str(path.readlink()))
    if stat.S_ISDIR(status.st_mode):
        return Entry("folder", mode, "")
    if not stat.S_ISREG(status.st_mode):
        return Entry("other", mode, stat.filemode(status.st_mode)[0])
    return Entry("file", mode, contents.sha256(path, status))


def _version(status: os.stat_result) -> tuple[int, ...]:
    """What is no longer the same when a file is written to, or when another one replaces it."""
    changes = (status.st_size, status.st_mtime_ns, status.st_ctime_ns)
    return (status.st_dev, status.st_ino, status.st_mode, *changes)


def _stored(descriptor: int, size: int) -> Iterator[int]:
    """The place of every block with something stored. What is between them are holes."""
    place = 0
    while place < size:
        try:
            place = os.lseek(descriptor, place, os.SEEK_DATA)
        except OSError as error:
            if error.errno == errno.ENXIO:  # There is only a hole until the end.
                return
            raise
        end = os.lseek(descriptor, place, os.SEEK_HOLE)
        yield from range(place - place % BLOCK, min(end, size), BLOCK)
        place = end + -end % BLOCK


def committed(root: Path) -> dict[str, Entry]:
    """A folder of this repository, as Git has it: of a file it only keeps whether it runs. The
    other permissions are the ones that the machine gave to its checkout."""
    return {path: replace(entry, mode=_kept(entry)) for path, entry in scan(root).items()}


def _kept(entry: Entry) -> int:
    if entry.kind == "link":
        return 0o777
    return 0o755 if entry.kind == "folder" or entry.mode & stat.S_IXUSR else 0o644


def tree_sha256(manifest: Manifest) -> str:
    return digest({path: asdict(entry) for path, entry in manifest.items()})


def digest(value: Any) -> str:
    """Of anything that can be written as JSON, whatever the order of its fields."""
    return hashlib.sha256(json.dumps(value, sort_keys=True).encode()).hexdigest()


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
