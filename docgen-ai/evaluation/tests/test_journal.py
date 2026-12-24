import json
import stat
import threading
from pathlib import Path

import pytest
from docgen_eval.journal import Journal, private_folder, write_private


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
