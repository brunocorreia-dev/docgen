"""Runs the program without installing anything: python horta.py hoje"""

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path[:0] = [str(package / "src") for package in sorted((ROOT / "packages").iterdir())]

from horta_cli.command import main  # noqa: E402  (the path above comes first)

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:], ROOT))
