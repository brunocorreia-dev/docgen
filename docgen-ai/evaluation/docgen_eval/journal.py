"""Files that only grow: one JSON object per line, and the private bodies next to them."""

import contextlib
import fcntl
import hashlib
import json
import os
import shutil
from collections.abc import Iterator, Mapping
from pathlib import Path
from typing import Any

PRIVATE_FILE = 0o600
PRIVATE_FOLDER = 0o700

CHAIN = "chain"
"""The last field of every line: the hash of all that comes before it in the file."""
END = b'"}'
SEAL = 64 + len(END)


def private_folder(path: Path) -> Path:
    """Creates the folder for the evaluator's user alone, whatever the umask is."""
    path.mkdir(mode=PRIVATE_FOLDER, parents=True, exist_ok=True)
    path.chmod(PRIVATE_FOLDER)
    return path


def remove_left(folder: Path) -> None:
    """What an evaluator that was killed left where there will be a new folder. Only for who has
    the lock of the evaluator: the work of another one looks the same."""
    with contextlib.suppress(FileNotFoundError):
        shutil.rmtree(folder)


def write_private(path: Path, data: bytes) -> None:
    """A new file for the evaluator's user alone. What was written once is never replaced."""
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, PRIVATE_FILE), "wb") as file:
        file.write(data)


def _keep_name(path: Path) -> None:
    """A new file is on the disk, and it is the folder that has its name."""
    folder = os.open(path.parent, os.O_RDONLY | os.O_DIRECTORY | os.O_CLOEXEC)
    try:
        os.fsync(folder)
    finally:
        os.close(folder)


class JournalError(Exception):
    """The file is not as it was written, so nobody can tell what it used to say."""


class Journal:
    """Appends records and never rewrites one.

    Each record reaches the disk before ``append`` returns, so what the evaluator believes to have
    recorded survives its own death.

    A line ends with the hash of everything before it in the file, which tells a line that was cut
    by a crash from one that was damaged. A crash cuts only the last line. That record was never
    finished, so it is ignored. The next one closes the line, and its hash answers for it from then
    on, as it does for all the lines above. Any other line that does not match was changed after it
    was written. The file is then refused and left as it is: to ignore the line could be to lose a
    result.
    """

    def __init__(self, path: Path) -> None:
        self.path = path

    def append(self, record: Mapping[str, Any]) -> None:
        if CHAIN in record:
            raise ValueError(f"{CHAIN} is a field of the journal")
        text = json.dumps({**record, CHAIN: ""}, ensure_ascii=False, allow_nan=False).encode()
        descriptor = os.open(
            self.path, os.O_WRONLY | os.O_CREAT | os.O_APPEND | os.O_CLOEXEC, PRIVATE_FILE
        )
        try:
            # The hash is of what is there now, so nobody else may write until this line is there.
            fcntl.flock(descriptor, fcntl.LOCK_EX)
            before = self.path.read_bytes()
            self._read(before)
            line = b"\n" if before and not before.endswith(b"\n") else b""
            line += text.removesuffix(END)
            line += hashlib.sha256(before + line).hexdigest().encode() + END + b"\n"
            written = os.write(descriptor, line)
            if written != len(line):
                raise OSError(f"{self.path.name}: the record was cut while it was written")
            os.fsync(descriptor)
            if not before:
                _keep_name(self.path)
        finally:
            os.close(descriptor)

    def __iter__(self) -> Iterator[dict[str, Any]]:
        return (record for _, record in self.lines())

    def lines(self) -> Iterator[tuple[int, dict[str, Any]]]:
        """Each record, with the number of its line. It raises if the file was damaged."""
        try:
            content = self.path.read_bytes()
        except FileNotFoundError:
            return iter(())
        return iter(self._read(content))

    def _read(self, content: bytes) -> list[tuple[int, dict[str, Any]]]:
        records = []
        doubtful = 0
        above = hashlib.sha256()
        *lines, last = content.split(b"\n")
        for number, line in enumerate((*lines, last), 1):
            chain = above.copy()
            chain.update(line[:-SEAL])
            if line[-SEAL:] == chain.hexdigest().encode() + END:
                record = json.loads(line)
                del record[CHAIN]
                records.append((number, record))
                doubtful = 0
            elif number <= len(lines):
                doubtful = doubtful or number
            above.update(line + b"\n")
        if doubtful:
            raise JournalError(
                f"{self.path.name} is not as it was written, from line {doubtful} on"
            )
        return records
