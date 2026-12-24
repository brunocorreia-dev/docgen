"""Two trees are the same only after everything in them was compared (plan, section 10.4)."""

import errno
import os
import stat
import tracemalloc
from collections.abc import Callable
from itertools import count, product
from pathlib import Path

import pytest
from docgen_eval.evaluation import EvaluationError, Key, Outcome, Workplace
from docgen_eval.manifest import BLOCK, ManifestError, differences, scan, tree_sha256
from docgen_eval.zone import Area

MIB = 1024 * 1024
BIG = 64 * MIB + 1
"""From this size on, only the size used to be compared."""
TERABYTE = 1 << 40
LIMIT = 2 * BLOCK + 10
FIRST, SECOND = (Key("e1", "baseline", "product+fake:1b", "case", n) for n in (1, 2))


def dense(size: int) -> bytes:
    """No block of it is a hole, and no two are the same."""
    blocks = (number.to_bytes(8) * (BLOCK // 8) for number in range(1, size // BLOCK + 2))
    return b"".join(blocks)[:size]


def put(path: Path, place: int, content: bytes) -> None:
    with path.open("r+b") as file:
        file.seek(place)
        file.write(content)


def sparse(path: Path, size: int) -> None:
    with path.open("wb") as file:
        file.truncate(size)


def fill(folder: Path) -> None:
    for number in count():
        (folder / str(number)).write_bytes(b"x" * 10_001)


@pytest.fixture
def tree(tmp_path: Path) -> Path:
    folder = tmp_path / "tree"
    folder.mkdir()
    return folder


# ---------- all of the content ----------


def test_one_byte_of_a_big_file_is_never_missed(tree: Path) -> None:
    path, content = tree / "big.bin", dense(BIG)
    path.write_bytes(content)
    before = scan(tree)
    for place in (0, BIG // 2, BIG - 1):
        put(path, place, bytes([content[place] ^ 1]))
        after = scan(tree)
        assert [(c.change, c.path) for c in differences(before, after)] == [("changed", "big.bin")]
        assert tree_sha256(after) != tree_sha256(before)
        put(path, place, content[place : place + 1])
        assert scan(tree) == before


def test_big_files_with_the_same_content_are_the_same(tmp_path: Path) -> None:
    content = dense(BIG)
    folders = [tmp_path / name for name in ("one", "same", "other")]
    for folder, data in zip(folders, (content, content, content[::-1]), strict=True):
        folder.mkdir()
        (folder / "big.bin").write_bytes(data)
    one, same, other = (scan(folder) for folder in folders)
    assert differences(one, same) == []
    assert tree_sha256(one) == tree_sha256(same)
    assert [c.path for c in differences(one, other)] == ["big.bin"]


def test_a_big_file_does_not_go_to_the_memory(tree: Path) -> None:
    (tree / "big.bin").write_bytes(dense(BIG))
    tracemalloc.start()
    try:
        scan(tree)
        _, peak = tracemalloc.get_traced_memory()
    finally:
        tracemalloc.stop()
    assert peak < MIB


def test_a_file_that_only_pretends_to_be_huge_is_compared_too(tree: Path) -> None:
    sparse(tree / "huge", TERABYTE)
    seen = [scan(tree, 0)]
    for place in (0, TERABYTE // 2, TERABYTE - 1):
        put(tree / "huge", place, b"x")
        seen.append(scan(tree, 3 * BLOCK))
    os.truncate(tree / "huge", TERABYTE + 1)
    seen.append(scan(tree, 3 * BLOCK))
    assert len({tree_sha256(found) for found in seen}) == len(seen)


def test_a_hole_is_the_zeros_it_reads_as(tmp_path: Path) -> None:
    """A copy of a file may have other holes, and it is still the same file."""
    content = bytearray(9 * BLOCK + 77)
    places = (BLOCK + 5, 6 * BLOCK, len(content) - 1)
    for place in places:
        content[place] = 1
    written, holes = tmp_path / "written", tmp_path / "holes"
    for folder in (written, holes):
        folder.mkdir()
    (written / "file").write_bytes(content)
    sparse(holes / "file", len(content))
    for place in places:
        put(holes / "file", place, b"\1")

    few = 2 * BLOCK + 77
    assert scan(written) == scan(holes, few)
    with pytest.raises(ManifestError):  # so one of them does have holes
        scan(written, few)


def test_two_contents_never_have_the_same_hash(tree: Path) -> None:
    """All the files of three blocks and a tail, with nothing or one of two values in each."""
    hashes = {}
    for blocks in product((bytes(BLOCK), b"a" * BLOCK, b"b" * BLOCK), repeat=3):
        for tail in (b"", b"\0", b"a", b"a\0"):
            content = b"".join(blocks) + tail
            (tree / "file").write_bytes(content)
            hashes[content] = scan(tree)["file"].content
    assert len(hashes) == len(set(hashes.values())) == 3**3 * 4


def test_the_permissions_alone_are_a_change(tree: Path) -> None:
    path = tree / "big.bin"
    sparse(path, BIG)
    path.chmod(0o644)
    before = scan(tree)
    path.chmod(0o755)
    after = scan(tree)
    assert before["big.bin"].content == after["big.bin"].content
    assert [(c.change, c.path) for c in differences(before, after)] == [("changed", "big.bin")]


def test_the_type_alone_is_a_change(tree: Path, tmp_path: Path) -> None:
    (tmp_path / "outside").write_text("x")
    thing = tree / "thing"
    kinds: list[tuple[str, Callable[[], object]]] = [
        ("file", lambda: thing.write_text("x")),
        ("link", lambda: thing.symlink_to(tmp_path / "outside")),
        ("link", lambda: thing.symlink_to(tmp_path / "nowhere")),
        ("other", lambda: os.mkfifo(thing)),
        ("other", lambda: os.mknod(thing, stat.S_IFSOCK | 0o666)),
    ]
    seen = []
    for kind, create in kinds:
        create()
        [entry] = scan(tree).values()
        assert entry.kind == kind
        seen.append(entry)
        thing.unlink()
    assert len(set(seen)) == len(seen)


# ---------- no more than the limit ----------


@pytest.mark.parametrize("sizes", [(LIMIT,), (10, 2 * BLOCK), (BLOCK, 0, BLOCK, 10)])
def test_the_limit_is_for_all_the_files_together(tree: Path, sizes: tuple[int, ...]) -> None:
    for number, size in enumerate(sizes):
        (tree / str(number)).write_bytes(b"x" * size)
    assert len(scan(tree, LIMIT)) == len(sizes)
    with (tree / "0").open("ab") as file:
        file.write(b"x")
    with pytest.raises(ManifestError, match="limit"):
        scan(tree, LIMIT)


def test_a_file_with_many_names_is_read_once(tree: Path) -> None:
    (tree / "0").write_bytes(b"x" * LIMIT)
    for name in range(1, 50):
        os.link(tree / "0", tree / str(name))
    found = scan(tree, LIMIT)
    assert len(found) == 50
    assert len(set(found.values())) == 1


@pytest.mark.zones
def test_nothing_that_fits_in_an_area_is_over_its_limit(tmp_path: Path) -> None:
    """If it could be, the evaluated code would decide when the evaluation stops."""
    with Area(tmp_path / "area", 2 * MIB) as area:
        sparse(area.folder / "huge", TERABYTE)
        with pytest.raises(OSError, match="No space left"):
            fill(area.folder)
        for name in range(50):
            os.link(area.folder / "0", area.folder / f"again-{name}")
        found = scan(area.folder, area.size)
        assert len(found) > 100 + 50
        with pytest.raises(ManifestError):  # the area is really full
            scan(area.folder, area.size // 2)


# ---------- what was not compared is not the same ----------


def replaced_by(create: Callable[[Path], object]) -> Callable[[Path, pytest.MonkeyPatch], None]:
    """Something else takes the place of the file between being listed and being opened."""

    def prepare(path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
        real = os.open

        def opened(name: Path, flags: int, *more: int) -> int:
            path.unlink()
            create(path)
            return real(name, flags, *more)

        monkeypatch.setattr(os, "open", opened)

    return prepare


def meanwhile(happens: Callable[[Path], object]) -> Callable[[Path, pytest.MonkeyPatch], None]:
    """Something happens to the file after its first block was read."""

    def prepare(path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
        real = os.pread

        def read(descriptor: int, length: int, place: int) -> bytes:
            block = real(descriptor, length, place)
            if place == 0:
                happens(path)
            return block

        monkeypatch.setattr(os, "pread", read)

    return prepare


def broken_disk(path: Path) -> None:
    raise OSError(errno.EIO, "Input/output error")


@pytest.mark.parametrize(
    ("prepare", "error"),
    [
        (meanwhile(lambda path: put(path, 0, b"y")), ManifestError),
        (meanwhile(lambda path: os.truncate(path, BLOCK)), ManifestError),
        (meanwhile(lambda path: os.truncate(path, 9 * BLOCK)), ManifestError),
        (meanwhile(broken_disk), OSError),
        (replaced_by(lambda path: path.write_bytes(b"x" * 3 * BLOCK)), ManifestError),
        (replaced_by(os.mkfifo), ManifestError),
        (replaced_by(lambda path: path.symlink_to("/etc/hostname")), OSError),
    ],
    ids=["written", "shorter", "longer", "broken disk", "another file", "a pipe", "a link"],
)
def test_a_file_that_was_not_read_in_full_has_no_hash(
    tree: Path,
    monkeypatch: pytest.MonkeyPatch,
    prepare: Callable[[Path, pytest.MonkeyPatch], None],
    error: type[Exception],
) -> None:
    path = tree / "file"
    path.write_bytes(b"x" * 3 * BLOCK)
    # The clock of the files is slow on some systems. The file is old, so any change shows.
    os.utime(path, (0, 0))
    prepare(path, monkeypatch)
    with pytest.raises(error):
        scan(tree)


def test_a_read_that_brings_less_is_not_taken_for_all(
    tree: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    (tree / "file").write_bytes(b"x" * BLOCK)
    real = os.pread
    monkeypatch.setattr(os, "pread", lambda d, length, place: real(d, length - 1, place))
    with pytest.raises(ManifestError):
        scan(tree)


@pytest.mark.parametrize(
    ("happens", "state", "cause"),
    [
        (lambda path: put(path, 0, b"y"), "invalid", "evaluator: ManifestError"),
        (broken_disk, "interrupted", "infrastructure: OSError EIO"),
    ],
    ids=["the tree changed", "the disk broke"],
)
def test_without_a_comparison_there_is_no_result(
    tree: Path,
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
    happens: Callable[[Path], object],
    state: str,
    cause: str,
) -> None:
    path = tree / "file"
    path.write_bytes(b"x" * 3 * BLOCK)
    os.utime(path, (0, 0))
    before = scan(tree)
    meanwhile(happens)(path, monkeypatch)

    def execute(key: Key, folder: Path) -> Outcome:
        return Outcome("concluded", (), {"success": differences(before, scan(tree)) == []})

    place = Workplace(tmp_path / "eval")
    _, outcome = next(place.run([FIRST, SECOND], execute))
    assert (outcome.state, outcome.causes) == (state, (cause,))
    assert place.executions.concluded() == {}
    if state == "invalid":
        with pytest.raises(EvaluationError):
            place.executions.begin(SECOND)
