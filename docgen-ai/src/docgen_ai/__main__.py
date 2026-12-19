import sys

from docgen_ai.runtime import ignore_terminal_interrupt, main

ignore_terminal_interrupt()
raise SystemExit(main(argv=sys.argv[1:]))
