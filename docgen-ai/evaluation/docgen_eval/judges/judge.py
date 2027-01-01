"""Runs inside the zone of the judge, next to the evaluated code: it reports and decides nothing.

    judge.py tests <folder>          one line for each test of the folder: {"test": id, "passed": …}
    judge.py check <module> <name>   what one hidden check observed: {"value": …} or {"raised": …}

The answers go to descriptor 3, so nothing that the evaluated code prints is taken for one. It runs
in the folder of the project, and only with the standard library.
"""

import importlib
import json
import os
import sys
import unittest


def answer(channel: int, value: object) -> None:
    os.write(channel, json.dumps(value).encode() + b"\n")


class Reported(unittest.TestResult):
    """The outcome of each test, by its identifier."""

    def __init__(self) -> None:
        super().__init__()
        self.passed: dict[str, bool] = {}

    def startTest(self, test: unittest.TestCase) -> None:
        super().startTest(test)
        self.passed[test.id()] = True

    def _failed(self, test: unittest.TestCase) -> None:
        self.passed[test.id()] = False

    def addError(self, test, error) -> None:  # type: ignore[no-untyped-def]
        self._failed(test)

    def addFailure(self, test, error) -> None:  # type: ignore[no-untyped-def]
        self._failed(test)

    def addSkip(self, test: unittest.TestCase, reason: str) -> None:
        self._failed(test)

    def addExpectedFailure(self, test, error) -> None:  # type: ignore[no-untyped-def]
        self._failed(test)

    def addUnexpectedSuccess(self, test: unittest.TestCase) -> None:
        self._failed(test)

    def addSubTest(self, test, subtest, error) -> None:  # type: ignore[no-untyped-def]
        if error is not None:
            self._failed(test)


def tests(channel: int, folder: str) -> None:
    result = Reported()
    unittest.defaultTestLoader.discover(folder).run(result)
    for name, passed in result.passed.items():
        answer(channel, {"test": name, "passed": passed})


def check(channel: int, module: str, name: str) -> None:
    try:
        value = getattr(importlib.import_module(module), name)()
    except Exception as error:
        answer(channel, {"raised": type(error).__name__})
    else:
        answer(channel, {"value": value})


if __name__ == "__main__":
    # Only this copy leads to the evaluator, and the programs that the code starts do not get it.
    own = os.dup(3)
    os.close(3)
    if sys.argv[1] == "tests":
        tests(own, sys.argv[2])
    else:
        check(own, *sys.argv[2:])
