"""PyInstaller entry point of the packaged engine (D-09); keep it in step with docgen_ai/__main__."""

import sys

from docgen_ai.runtime import ignore_terminal_interrupt, main

ignore_terminal_interrupt()
raise SystemExit(main(argv=sys.argv[1:]))
