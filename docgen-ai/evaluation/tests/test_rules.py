"""The rules of DocGen that the evaluator repeats, compared with the code of DocGen itself.

If one of these fails after a change in DocGen, the copy in ``changes`` or in ``proposal`` has to
change too. Otherwise a right answer would count as a mistake, or a mistake as a right one.
"""

import base64
import random
import shutil
import subprocess
from collections.abc import Callable, Sequence
from pathlib import Path

import pytest
from docgen_eval.changes import File, _as_shown
from docgen_eval.product import Product
from docgen_eval.proposal import REDACTED, RefusedError, apply

QUESTIONS = 5000
ENDS = (["\n"], ["\r\n"], ["\n", "\r\n"], ["\n", "\r"], ["\n", "\r\n", "\r"])
WORDS = [
    *("a", "b", "", " ", "-", "+", "\t", "\f", "\v", "\u0085", "\u2028", "\u240d", "\u00e9"),
    *("@@ -1,1 +1,1 @@", "\\ No newline at end of file"),
]
LETTERS = ["a", "b", "x", " ", "\n", "\t", "\r\n", "\u00e9", "\u00a0", "foo", REDACTED, "[RED"]
JOINED = [
    *("\u200d", "\ufe0f\u200d", "\ufe0f", "\U0001f469", "\U0001f4bb", "\u2764", "\U0001f525"),
    *("\u2194", "\u00a9", "#", "\u20e3", "\U0001f3fd"),
]
HIDDEN = [
    *("\x00", "\x1b", "\r", "\x7f", "\u0085", "\u00ad", "\u200b", "\u2028", "\u202e", "\u2060"),
    *("\ufeff", "\u115f", "\u1160", "\u3164", "\uffa0", "\U000e0041"),
]
# None is too long for the disk. The evaluator refuses such a name, and DocGen fails to write it.
NAMES = [
    *("src", "a", "app.py", "", ".", "..", "...", "~", ".env", "x ", " x", "x.", "x\ny"),
    *("CON", "con.txt", "com1", "LPT\u00b9.x", "aux", "auxiliar", "comma.py", "COM0", "com10"),
    *("a:b", "C:", "a*b", "a?b", "a|b", 'a"b', "<a>", "\x1f", "\x7f", "\u0085", "\u00a0", "\u3164"),
    *("\u200d", "a\u200bb", "\U0001f469\u200d\U0001f4bb"),
]
BEFORE_A_PATH = ["", "", "", "./", "././", "/", " ", "\n", "\u00a0", "\u3000", "\\", ".\\", " ./"]
AFTER_A_PATH = ["", "", "", " ", "\t", "/", "\n", "\u2003", "\u202f"]

type Question = Sequence[str]
type DocGen = Callable[[list[Question]], list[str | None]]


@pytest.fixture(scope="module")
def docgen(product: Product) -> DocGen:
    """What DocGen answers to each question, or None if it refuses."""
    source = Path(__file__).with_name("Rules.java")

    def ask(questions: list[Question]) -> list[str | None]:
        lines = [" ".join(_encoded(part) for part in question) for question in questions]
        command = ["java", "-cp", f"{product.package}/lib/app/*", str(source)]
        ran = subprocess.run(command, input="\n".join(lines), capture_output=True, text=True)
        assert ran.returncode == 0, ran.stderr
        answers = ran.stdout.splitlines()
        assert len(answers) == len(questions)
        return [None if a == "-" else base64.b64decode(a).decode() for a in answers]

    return ask


def _encoded(text: str) -> str:
    return base64.b64encode(text.encode()).decode()


def test_a_diff_is_read_as_docgen_writes_it(docgen: DocGen) -> None:
    chance = random.Random(8)  # noqa: S311 - the same ones every time

    def changed(text: str, pieces: list[str]) -> str:
        at = chance.randrange(len(text) + 1)
        return text[:at] + chance.choice(pieces) + text[at + chance.randrange(3) :]

    texts = []
    while len(texts) < QUESTIONS:
        pieces = WORDS + chance.choice(ENDS) * 8
        old = "".join(chance.choices(pieces, k=chance.randrange(16)))
        new = changed(old, pieces)
        # What a file could have in the place of what was shown: most often, another end of line.
        other = chance.choice(
            [changed(new, ["\n", "\r\n", "\r"]), changed(new, WORDS), new.replace("\r\n", "\n")]
        )
        if new != old:
            texts.append((old, new, other))

    diffs = docgen([("diff", old, after) for old, *both in texts for after in both])
    seen = set()
    for (old, new, other), shown, another in zip(texts, diffs[::2], diffs[1::2], strict=True):
        assert shown is not None
        before, right, wrong = (File(text.encode(), 0o644) for text in (old, new, other))
        assert _as_shown(before, right, shown), (old, new, shown)
        assert _as_shown(before, wrong, shown) is (shown == another), (old, new, other, shown)
        seen.add(shown == another)
    assert seen == {True, False}


def test_a_change_is_applied_as_docgen_does(docgen: DocGen, tmp_path: Path) -> None:
    chance = random.Random(8)  # noqa: S311 - the same ones every time

    def pieces(most: int) -> list[str]:
        pool = chance.choice([["a", "b"], LETTERS, LETTERS + JOINED, LETTERS + JOINED + HIDDEN])
        return chance.choices(pool, k=chance.randrange(most))

    def text(most: int) -> str:
        return "".join(pieces(most))

    def path() -> str:
        names = [chance.choice(NAMES[: chance.choice([3, len(NAMES)])]) for _ in range(3)]
        written = chance.choice("//\\").join(names[: chance.randrange(1, 4)])
        return chance.choice(BEFORE_A_PATH) + written + chance.choice(AFTER_A_PATH)

    def edits() -> list[str]:
        # As every file of the cases, the one that changes has no return and no byte order mark.
        before = [piece for piece in pieces(14) if piece not in ("\r\n", "\r", "\ufeff")]
        parts = ["".join(before)]
        for _ in range(chance.randrange(1, 4)):
            at = chance.randrange(len(before) + 1)
            find = "".join(before[at : at + chance.randrange(1, 4)]) or "a"
            parts += [find, chance.choice([find, find * 2, "", text(5), find + text(3)])]
        return parts

    asked: list[Question] = []
    for _ in range(QUESTIONS // 3):
        asked += [("path", path()), ("create", text(8)), ("modify", *edits())]
    answers = docgen(asked)
    for question, answer in zip(asked, answers, strict=True):
        assert _evaluator(question, tmp_path / "repository") == answer, question
    for kind in ("path", "create", "modify"):
        of_a_kind = [a is None for q, a in zip(asked, answers, strict=True) if q[0] == kind]
        assert 0.1 < sum(of_a_kind) / len(of_a_kind) < 0.9


def _evaluator(question: Question, repository: Path) -> str | None:
    kind, *parts = question
    repository.mkdir()
    file, change = repository / "file", {"action": "create", "path": "file", "content": "x"}
    if kind == "modify":
        file.write_bytes(parts[0].encode())
        pairs = zip(parts[1::2], parts[2::2], strict=True)
        edits = [{"find": find, "replace": replace} for find, replace in pairs]
        done = {"action": "modify", "path": "file", "edits": edits}
    else:
        done = change | {"path" if kind == "path" else "content": parts[0]}
    try:
        [(_, path)] = apply({"summary": "", "changes": [done]}, repository)
        return path if kind == "path" else file.read_bytes().decode()
    except RefusedError:
        return None
    finally:
        shutil.rmtree(repository)
