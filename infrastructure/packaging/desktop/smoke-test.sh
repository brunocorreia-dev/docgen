#!/usr/bin/env bash
# Starts the packaged DocGen app-image in smoke-test mode and checks that the window opened.
#
# Usage: infrastructure/packaging/desktop/smoke-test.sh [APP_IMAGE_DIR | LAUNCHER]
#   default: docgen-desktop/target/package/app-image
#   LAUNCHER: path of an installed launcher, e.g. /opt/docgen/bin/DocGen
# On Linux without a display, run it under xvfb-run.
#
# The check reads the application log instead of stdout because the Windows launcher is a GUI
# program without a console.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
image="${1:-$repo_root/docgen-desktop/target/package/app-image}"

if [[ -f "$image" ]]; then
  launcher="$image"
else
  case "$(uname -s)" in
  Linux*) launcher="$image/DocGen/bin/DocGen" ;;
  Darwin*) launcher="$image/DocGen.app/Contents/MacOS/DocGen" ;;
  MINGW* | MSYS* | CYGWIN*) launcher="$image/DocGen/DocGen.exe" ;;
  *) echo "unsupported OS" >&2; exit 1 ;;
  esac
fi
[[ -x "$launcher" ]] || { echo "launcher not found: $launcher" >&2; exit 1; }

data_dir="$(mktemp -d)"
trap 'rm -rf "$data_dir"' EXIT
data_dir_arg="$data_dir"
if command -v cygpath >/dev/null 2>&1; then
  data_dir_arg="$(cygpath -w "$data_dir")"
fi

# macOS has no GNU timeout by default; run without a limit there (the CI job has its own).
limit=()
if command -v timeout >/dev/null 2>&1; then
  limit=(timeout 180)
elif command -v gtimeout >/dev/null 2>&1; then
  limit=(gtimeout 180)
fi

set +e
JAVA_TOOL_OPTIONS="-Ddocgen.smoke-test=true -Ddocgen.data-dir=$data_dir_arg" \
  ${limit[@]+"${limit[@]}"} "$launcher"
status=$?
set -e

log="$data_dir/logs/docgen.log"
if [[ "$status" -eq 0 ]] && grep -q "DOCGEN_SMOKE_OK" "$log" 2>/dev/null; then
  echo "smoke test passed: window shown and application exited cleanly"
  exit 0
fi
echo "smoke test failed (exit status $status)" >&2
[[ -f "$log" ]] && tail -n 50 "$log" >&2
exit 1
