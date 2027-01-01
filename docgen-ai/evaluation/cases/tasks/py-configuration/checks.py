"""Hidden checks: one function for each, which returns what it observed."""

import json
import re
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, "src")

from settings import Settings, load
from uploader import Uploader, UploadError


class Server:
    """Refuses each part a number of times before it takes it."""

    def __init__(self, refusals):
        self.refusals = refusals
        self.calls = 0
        self._left = {}

    def __call__(self, server, part, timeout):
        self.calls += 1
        left = self._left.setdefault(part, self.refusals)
        if left:
            self._left[part] = left - 1
            raise OSError("no answer")


def sent(refusals, content=b"a", **settings):
    server = Server(refusals)
    try:
        result = Uploader(Settings("example", chunk_kb=1, **settings), server).upload(content)
    except UploadError:
        result = "UploadError"
    return [result, server.calls]


def default():
    return Settings("example").retries


def from_the_file():
    with tempfile.TemporaryDirectory() as folder:
        file = Path(folder, "settings.json")
        file.write_text(json.dumps({"server": "example", "retries": 5}), encoding="utf-8")
        return load(file).retries


def the_other_settings_stay():
    settings = Settings("example")
    return [settings.chunk_kb, settings.timeout]


def less_than_the_lowest():
    Settings("example", retries=-1)


def more_than_the_highest():
    Settings("example", retries=6)


def tries_again_until_it_goes():
    return sent(2)


def gives_up_after_the_retries():
    return sent(9)


def zero_is_a_single_try():
    return sent(9, retries=0)


def each_part_has_its_own_retries():
    return sent(2, b"a" * 1024 + b"b" * 1024)


def in_the_readme():
    lines = Path("README.md").read_text(encoding="utf-8").splitlines()
    rows = [line for line in lines if line.lstrip().startswith("|") and "retries" in line]
    return any(re.search(r"\|\s*2\s*\|", row) and "0" in row and "5" in row for row in rows)
