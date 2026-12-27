import json
import os
import stat
import threading
from pathlib import Path

import pytest
from docgen_eval.journal import (
    Journal,
    JournalError,
    private_folder,
    remove_left,
    write_private,
)


def mode(path: Path) -> int:
    return stat.S_IMODE(path.stat().st_mode)


def test_records_are_read_in_the_order_they_were_written(tmp_path: Path) -> None:
    journal = Journal(tmp_path / "runs.jsonl")
    assert list(journal) == []

    journal.append({"n": 1, "case": "validação"})
    journal.append({"n": 2})

    assert list(Journal(journal.path)) == [{"n": 1, "case": "validação"}, {"n": 2}]


def test_a_line_cut_by_a_crash_does_not_take_the_next_one_with_it(tmp_path: Path) -> None:
    journal = Journal(tmp_path / "runs.jsonl")
    journal.append({"n": 1})
    with journal.path.open("ab") as file:
        file.write(b'{"n": 2, "cau')

    journal.append({"n": 3})

    assert list(journal) == [{"n": 1}, {"n": 3}]
    assert journal.path.read_bytes().splitlines()[1] == b'{"n": 2, "cau'


def test_a_record_is_on_the_disk_before_anybody_counts_on_it(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    journal, synced = Journal(tmp_path / "runs.jsonl"), []

    def sync(descriptor: int) -> None:
        name = Path(os.readlink(f"/proc/self/fd/{descriptor}")).name
        synced.append((name, list(journal)))

    monkeypatch.setattr(os, "fsync", sync)
    journal.append({"n": 1})
    journal.append({"n": 2})
    one, both = [{"n": 1}], [{"n": 1}, {"n": 2}]
    # The name of a new file is in its folder, and without it the file would be lost.
    assert synced == [("runs.jsonl", one), (tmp_path.name, one), ("runs.jsonl", both)]


def test_a_crash_may_cut_the_last_line_anywhere(tmp_path: Path) -> None:
    journal = Journal(tmp_path / "runs.jsonl")
    first, second = {"n": 1}, {"n": 2, "case": "validação"}
    journal.append(first)
    start = journal.path.stat().st_size
    journal.append(second)
    whole = journal.path.read_bytes()

    for size in range(start, len(whole)):
        journal.path.write_bytes(whole[:size])
        # Without the end of the line alone, the record is all there.
        found = [first, second] if size == len(whole) - 1 else [first]
        assert list(journal) == found
        # The line is still known for what it is after more records, read by somebody else.
        for n in (3, 4):
            journal.append({"n": n})
            found.append({"n": n})
            assert list(Journal(journal.path)) == found
        assert journal.path.read_bytes().startswith(whole[:size])


@pytest.fixture
def cut_and_closed(tmp_path: Path) -> Journal:
    """Three records, with a line that was cut between the first and the second."""
    journal = Journal(tmp_path / "runs.jsonl")
    journal.append({"n": 1})
    with journal.path.open("ab") as file:
        file.write(b'{"n": 2, "cau')
    journal.append({"n": 3})
    journal.append({"n": 4})
    return journal


def refused(journal: Journal, content: bytes) -> str:
    """Nothing is read from the file or added to it. Returns what the evaluator is told."""
    journal.path.write_bytes(content)
    with pytest.raises(JournalError):
        list(journal)
    with pytest.raises(JournalError) as refusal:
        journal.append({"n": 5})
    assert journal.path.read_bytes() == content
    return str(refusal.value)


def test_any_byte_that_changed_is_noticed(cut_and_closed: Journal) -> None:
    whole = cut_and_closed.path.read_bytes()
    for place in range(len(whole) - 1):
        refused(cut_and_closed, whole[:place] + bytes([whole[place] ^ 1]) + whole[place + 1 :])


def test_lines_are_not_lost_repeated_or_moved(cut_and_closed: Journal) -> None:
    first, cut, third, fourth = cut_and_closed.path.read_bytes().splitlines(keepends=True)
    for lines in (
        (cut, third, fourth),
        (first, third, fourth),
        (first, cut, fourth),
        (first, first, cut, third, fourth),
        (first, cut, third, fourth, fourth),
        (first, cut, fourth, third),
        (first, cut, third, b"\n", fourth),
        (first, cut, third, fourth, b"\n"),
        (first, cut, third, b'{"n": 4}\n'),
        (first, cut),
    ):
        refused(cut_and_closed, b"".join(lines))


def test_the_refusal_says_where_and_not_what(cut_and_closed: Journal) -> None:
    cut_and_closed.append({"n": 5, "text": "something private"})
    cut_and_closed.append({"n": 6})
    content = cut_and_closed.path.read_bytes()
    said = refused(cut_and_closed, content.replace(b"something", b"anything"))
    assert said == "runs.jsonl is not as it was written, from line 5 on"


def test_the_hash_is_a_field_of_the_journal(tmp_path: Path) -> None:
    journal = Journal(tmp_path / "runs.jsonl")
    with pytest.raises(ValueError, match="chain"):
        journal.append({"chain": "mine"})
    assert not journal.path.exists()


def test_several_writers_of_the_same_file_wait_for_each_other(tmp_path: Path) -> None:
    path = tmp_path / "runs.jsonl"

    def write(writer: int) -> None:
        for n in range(10):
            Journal(path).append({"writer": writer, "n": n})

    threads = [threading.Thread(target=write, args=(writer,)) for writer in range(4)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    assert len(list(Journal(path))) == 40


def test_records_written_at_the_same_time_are_never_mixed(tmp_path: Path) -> None:
    journal = Journal(tmp_path / "calls.jsonl")

    def write(writer: int) -> None:
        for n in range(20):
            journal.append({"writer": writer, "n": n, "text": "x" * 2000})

    threads = [threading.Thread(target=write, args=(writer,)) for writer in range(4)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()

    lines = journal.path.read_text().splitlines()
    assert len(lines) == 80
    assert {(r["writer"], r["n"]) for r in map(json.loads, lines)} == {
        (writer, n) for writer in range(4) for n in range(20)
    }


def test_what_is_private_is_for_one_user(tmp_path: Path) -> None:
    folder = private_folder(tmp_path / "a" / "bodies")
    write_private(folder / "0001.request.json", b"{}")
    journal = Journal(folder / "calls.jsonl")
    journal.append({})

    assert mode(folder) == 0o700
    assert mode(folder / "0001.request.json") == mode(journal.path) == 0o600


def test_a_stored_body_is_never_replaced(tmp_path: Path) -> None:
    write_private(tmp_path / "body", b"first")

    with pytest.raises(FileExistsError):
        write_private(tmp_path / "body", b"second")

    assert (tmp_path / "body").read_bytes() == b"first"


def test_only_a_folder_that_is_not_there_is_nothing_to_remove(tmp_path: Path) -> None:
    """Whatever else goes wrong is told, and not left for the next one to find."""
    left = tmp_path / "session"
    remove_left(left)
    (left / "judge" / "tools").mkdir(parents=True)
    remove_left(left)
    assert not left.exists()
    left.touch()
    with pytest.raises(NotADirectoryError):
        remove_left(left)
