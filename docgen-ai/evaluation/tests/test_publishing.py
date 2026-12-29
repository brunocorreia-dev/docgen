"""What leaves the folder of the evaluator, and how another machine goes on (plan, 6.4 and 10.6)."""

import os
import signal
import stat
import subprocess
import sys
import tarfile
from pathlib import Path

import pytest
from conftest import CONFIRMED
from docgen_eval.evaluation import Executions, Key, Outcome, Workplace
from docgen_eval.journal import Journal
from docgen_eval.publishing import (
    CHECKOUT,
    EXECUTIONS,
    FACTS,
    RECORDS,
    PublishingError,
    go_on,
    pack,
    publish,
)

KEYS = [Key("e1", "baseline", "a model", case, 1) for case in ("one", "two", "three")]
KILLED = """
import os, signal, sys
from pathlib import Path
from docgen_eval import publishing

write, left, kept = publishing.write_private, [int(sys.argv[1])], float(sys.argv[2])

def killed(path, data):
    left[0] -= 1
    write(path, data if left[0] else data[:int(len(data) * kept)])
    if not left[0]:
        os.kill(os.getpid(), signal.SIGKILL)

publishing.write_private = killed
publishing.go_on(Path(sys.argv[3]), Path(sys.argv[4]))
"""
"""Goes on from what was published, and is killed in the so many-th file that it writes."""
PACK_KILLED = """
import os, signal, sys, tarfile
from pathlib import Path
from docgen_eval import publishing

add, left = tarfile.TarFile.add, [int(sys.argv[1])]

def killed(archive, *rest, **named):
    left[0] -= 1
    if not left[0]:
        os.kill(os.getpid(), signal.SIGKILL)
    add(archive, *rest, **named)

tarfile.TarFile.add = killed
publishing.pack(Path(sys.argv[2]), Path(sys.argv[3]))
"""
"""Packs what is private, and is killed before the so many-th entry of the package."""


def work(folder: Path, keys: list[Key], result: str = "done") -> list[Key]:
    """Runs what has no result yet, in the folder of an evaluator."""

    def execute(key: Key, private: Path) -> Outcome:
        (private / "answer.txt").write_text("what the model answered")
        return Outcome("concluded", (), {"text": result, **CONFIRMED})

    place = Workplace(folder)
    try:
        return [key for key, _ in place.run(keys, execute)]
    finally:
        place.close()


def published_in(results: Path) -> Path:
    """Both records. Only how they are copied matters, so any text will do."""
    results.mkdir()
    for name in RECORDS:
        (results / name).write_text(f"a line of {name}\nand another one\n")
    return results


def test_another_machine_goes_on_from_what_was_published(tmp_path: Path) -> None:
    results = tmp_path / "results"
    assert not go_on(tmp_path / "first", results)
    assert work(tmp_path / "first", KEYS[:2]) == KEYS[:2]
    publish(tmp_path / "first", results)

    # Nothing of the first machine is there but the records.
    assert go_on(tmp_path / "second", results)
    assert work(tmp_path / "second", KEYS) == KEYS[2:]
    publish(tmp_path / "second", results)
    assert Executions(Journal(results / EXECUTIONS)).concluded().keys() == set(KEYS)
    # The first one would now begin again what the second one did.
    with pytest.raises(PublishingError, match="lines that this folder does not"):
        go_on(tmp_path / "first", results)
    with pytest.raises(PublishingError, match="lines that are not here"):
        publish(tmp_path / "first", results)


def test_another_f0_takes_the_place_of_the_one_before(tmp_path: Path) -> None:
    published = tmp_path / "f0"
    work(tmp_path / "one", KEYS)
    work(tmp_path / "another", KEYS[:1])
    publish(tmp_path / "one", published)
    with pytest.raises(PublishingError, match="lines that are not here"):
        publish(tmp_path / "another", published)
    publish(tmp_path / "another", published, instead=True)
    assert Executions(Journal(published / EXECUTIONS)).concluded().keys() == set(KEYS[:1])


def test_a_folder_with_its_own_record_keeps_it(tmp_path: Path) -> None:
    results = tmp_path / "results"
    work(tmp_path / "one", KEYS[:1])
    publish(tmp_path / "one", results)
    work(tmp_path / "one", KEYS)
    assert not go_on(tmp_path / "one", results)
    assert work(tmp_path / "one", KEYS) == []


@pytest.mark.parametrize("kept", [0.5, 1], ids=["in the middle", "at the end"])
@pytest.mark.parametrize("file", [1, 2])
def test_a_copy_that_was_cut_is_made_again(tmp_path: Path, file: int, kept: float) -> None:
    """A part of what was published does not look like the record of this folder."""
    results, folder = published_in(tmp_path / "results"), tmp_path / "second"
    child = [sys.executable, "-c", KILLED, str(file), str(kept), str(folder), str(results)]
    done = subprocess.run(child, cwd=Path(__file__).parents[1])
    assert done.returncode == -signal.SIGKILL

    go_on(folder, results)
    assert {name: (folder / name).read_bytes() for name in RECORDS} == {
        name: (results / name).read_bytes() for name in RECORDS
    }


def test_facts_of_its_own_are_not_a_copy_that_was_cut(tmp_path: Path) -> None:
    """A session that opened here and showed nothing yet leaves them alone, without executions."""
    results, folder = published_in(tmp_path / "results"), tmp_path / "second"
    folder.mkdir()
    (folder / FACTS).write_text("a line of another session\n")
    with pytest.raises(PublishingError, match="lines that this folder does not"):
        go_on(folder, results)
    assert {file.name: file.read_text() for file in folder.iterdir()} == {
        FACTS: "a line of another session\n"
    }


def test_a_record_with_a_folder_of_this_machine_is_not_published(tmp_path: Path) -> None:
    folder = tmp_path / "eval"
    work(folder, KEYS[:1], result=f"failed in {folder}/attempts")
    with pytest.raises(PublishingError, match="name of a folder"):
        publish(folder, tmp_path / "results")
    assert not (tmp_path / "results").exists()


def test_the_private_part_goes_to_the_author_and_not_to_the_repository(tmp_path: Path) -> None:
    folder, file = tmp_path / "eval", tmp_path / "private.tar.gz"
    work(folder, KEYS[:1])
    pack(folder, file)
    assert stat.S_IMODE(file.stat().st_mode) == 0o600
    with tarfile.open(file) as archive:
        entries = archive.getmembers()
    assert any(entry.name.endswith("/answer.txt") for entry in entries)
    assert {(entry.uname, entry.gname) for entry in entries} == {("", "")}
    with pytest.raises(FileExistsError):
        pack(folder, file)
    with pytest.raises(PublishingError, match="not for the repository"):
        pack(folder, CHECKOUT / "private.tar.gz")


@pytest.mark.parametrize("entry", [1, 3])
def test_a_package_that_was_cut_does_not_look_like_a_whole_one(tmp_path: Path, entry: int) -> None:
    folder, kept = tmp_path / "eval", tmp_path / "kept"
    work(folder, KEYS)
    kept.mkdir()
    file = kept / "private.tar.gz"
    child = [sys.executable, "-c", PACK_KILLED, str(entry), str(folder), str(file)]
    done = subprocess.run(child, cwd=Path(__file__).parents[1])
    assert done.returncode == -signal.SIGKILL
    assert not file.exists()
    (left,) = kept.iterdir()
    assert left.suffix == ".partial"
    assert stat.S_IMODE(left.stat().st_mode) == 0o600

    pack(folder, file)
    with tarfile.open(file) as archive:
        names = archive.getnames()
    assert EXECUTIONS in names
    assert sum(name.endswith("/answer.txt") for name in names) == len(KEYS)
    assert sorted(kept.iterdir()) == sorted([file, left])


@pytest.mark.parametrize("links", [True, False], ids=["with links", "without links"])
def test_a_package_never_takes_the_name_of_a_file_that_is_there(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, links: bool
) -> None:
    """Neither when the file appears while the package is made, nor on the disk of a pen drive."""
    folder, file = tmp_path / "eval", tmp_path / "private.tar.gz"
    work(folder, KEYS[:1])
    if not links:

        def refused(*_: object) -> None:
            raise PermissionError("no links here")

        monkeypatch.setattr("os.link", refused)
    sync = os.fsync

    def meanwhile(descriptor: int) -> None:
        sync(descriptor)
        file.write_text("of someone else")

    with monkeypatch.context() as patched:
        patched.setattr("os.fsync", meanwhile)
        with pytest.raises(FileExistsError):
            pack(folder, file)
    assert file.read_text() == "of someone else"
    file.unlink()

    pack(folder, file)
    assert tarfile.is_tarfile(file)
    assert not list(tmp_path.glob("*.partial"))
