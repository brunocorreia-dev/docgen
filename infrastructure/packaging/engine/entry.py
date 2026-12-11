"""PyInstaller entry point of the packaged engine (D-09)."""

import sys

from docgen_ai.runtime import main

raise SystemExit(main(argv=sys.argv[1:]))
