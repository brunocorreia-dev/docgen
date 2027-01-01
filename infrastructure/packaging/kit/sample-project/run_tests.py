"""Runs the tests of every package with the standard library, without installing anything."""

import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent


def main() -> int:
    packages = sorted((ROOT / "packages").iterdir())
    sys.path[:0] = [str(package / "src") for package in packages]
    suite = unittest.TestSuite(
        unittest.TestLoader().discover(str(package / "tests")) for package in packages
    )
    return 0 if unittest.TextTestRunner().run(suite).wasSuccessful() else 1


if __name__ == "__main__":
    sys.exit(main())
