"""What leaves the folder of the evaluator, and how the next session goes on (plan, 6.4 and 10.6).

The machine may be thrown away at the end of a session. The records only have what can be
published, so they go to the repository, next to the cases. Everything else is private: what the
models received and answered, and the files that they left.
"""

import errno
import os
import re
import socket
import tarfile
import tempfile
from pathlib import Path

from docgen_eval.case import CASES
from docgen_eval.evaluation import Executions
from docgen_eval.facts import Facts
from docgen_eval.journal import Journal, private_folder, write_private
from docgen_eval.zone import homes

CHECKOUT = Path(__file__).resolve().parents[3]
RESULTS = CASES.parent / "results"
EXECUTIONS, FACTS = "executions.jsonl", "facts.jsonl"
RECORDS = (EXECUTIONS, FACTS)
PRIVATE = ("attempts", "inference")


class PublishingError(Exception):
    """The records here and the published ones are not of the same history, or they have something
    that is not evidence."""


def publish(folder: Path, results: Path = RESULTS, *, instead: bool = False) -> None:
    """Copies the records to the repository. What is already there has to be their beginning, or
    results would be lost. F0 measures nothing, so the new one goes ``instead`` of the old one.
    A result that nobody confirmed is not published as one of the model of its name."""
    texts = {name: _read(folder / name) for name in RECORDS}
    for name, text in texts.items():
        if not instead and not text.startswith(_read(results / name)):
            raise PublishingError(f"{name}: the published one has lines that are not here")
        if any(word in text for word in _of_this_machine(folder)):
            raise PublishingError(f"{name}: it has the name of a folder or of the machine")
    results_here = Executions(Journal(folder / EXECUTIONS)).concluded().values()
    facts = Facts(Journal(folder / FACTS))
    if unknown := sum(not facts.counts(end) for end in results_here):
        raise PublishingError(
            f"{EXECUTIONS}: nobody confirmed which model gave {unknown} of the results"
        )
    results.mkdir(parents=True, exist_ok=True)
    for name, text in texts.items():
        (results / name).write_bytes(text)


def go_on(folder: Path, results: Path = RESULTS) -> bool:
    """Brings the published records to a new folder. A folder that has its own keeps them, unless
    it lacks a part of what is published: its results would be taken for the only ones."""
    published = {name: _read(results / name) for name in RECORDS}
    # The executions come last: until they are there, a copy that was cut is made again.
    if not (folder / EXECUTIONS).exists() and published[FACTS].startswith(_read(folder / FACTS)):
        private_folder(folder)
        for name in (FACTS, EXECUTIONS):
            if published[name]:
                partial = folder / f"{name}.partial"
                partial.unlink(missing_ok=True)
                write_private(partial, published[name])
                partial.replace(folder / name)
        return any(published.values())
    for name, text in published.items():
        if not _read(folder / name).startswith(text):
            raise PublishingError(f"{name}: the published one has lines that this folder does not")
    return False


def pack(folder: Path, file: Path) -> None:
    """Everything that is private, in a file for the author to keep. Without it, a check that is
    corrected later needs the executions again."""
    if file.resolve().is_relative_to(CHECKOUT):
        raise PublishingError("what the models received and answered is not for the repository")
    if file.exists():
        raise FileExistsError(errno.EEXIST, os.strerror(errno.EEXIST), str(file))
    # Only a whole package has the name that was asked for. What a cut leaves has another one, and
    # is as private as the package.
    descriptor, name = tempfile.mkstemp(".partial", f"{file.name}.", file.parent)
    partial = Path(name)
    try:
        with os.fdopen(descriptor, "wb") as raw:
            with tarfile.open(fileobj=raw, mode="w:gz") as archive:
                for name in (*RECORDS, *PRIVATE):
                    if (folder / name).exists():
                        archive.add(folder / name, name, filter=_without_owner)
            raw.flush()
            os.fsync(raw.fileno())
        _name(partial, file)
    finally:
        partial.unlink(missing_ok=True)


def _name(partial: Path, file: Path) -> None:
    """Gives the file its name, and never the one of a file that is there."""
    try:
        os.link(partial, file)
    except FileExistsError:
        raise
    except OSError as error:
        # The disk has no links, as the one of a pen drive.
        if file.exists():
            raise FileExistsError(errno.EEXIST, os.strerror(errno.EEXIST), str(file)) from error
        partial.rename(file)


def _without_owner(entry: tarfile.TarInfo) -> tarfile.TarInfo:
    entry.uname = entry.gname = ""
    return entry


def _read(file: Path) -> bytes:
    return file.read_bytes() if file.exists() else b""


def _of_this_machine(folder: Path) -> list[bytes]:
    """What a record never has. A name that is a common word, as the one of a user, says nothing."""
    host = socket.gethostname()
    names = [str(path) for path in (folder.resolve(), CHECKOUT, *homes())]
    names += [host] if re.search(r"[\d.-]", host) else []
    return [name.encode() for name in names]
