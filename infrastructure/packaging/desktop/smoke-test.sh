#!/usr/bin/env bash
# Starts the packaged DocGen app-image in smoke-test mode and checks that:
#   - the main window opened;
#   - the bundled engine started, and one echo went through it (EP03-T11);
#   - the engine process is gone once the application has exited (no orphan);
#   - with DOCGEN_SMOKE_KEY_PROTECTION set, that the database key is protected that way.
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
JAVA_TOOL_OPTIONS="-Ddocgen.smoke-test=true -Ddocgen.smoke-test.engine=true -Ddocgen.data-dir=$data_dir_arg" \
  ${limit[@]+"${limit[@]}"} "$launcher"
status=$?
set -e

log="$data_dir/logs/docgen.log"
fail() {
  echo "smoke test failed: $1 (exit status $status)" >&2
  [[ -f "$log" ]] && tail -n 50 "$log" >&2
  exit 1
}
[[ "$status" -eq 0 ]] || fail "application exited with an error"
grep -q "DOCGEN_SMOKE_OK" "$log" 2>/dev/null || fail "main window not shown"
engine_line="$(grep "DOCGEN_SMOKE_ENGINE_OK" "$log" 2>/dev/null | tail -n 1 || true)"
[[ -n "$engine_line" ]] || fail "engine did not answer"
pid="$(echo "$engine_line" | sed -n 's/.*pid=\([0-9][0-9]*\).*/\1/p')"
[[ -n "$pid" ]] || fail "engine pid not logged"
# With DOCGEN_SMOKE_KEY_PROTECTION=dpapi|keychain|secret-service|file, the database key must be
# protected that way (ADR 0009): this checks that the packaged runtime reaches the system vault.
if [[ -n "${DOCGEN_SMOKE_KEY_PROTECTION:-}" ]]; then
  key_file="$data_dir/keys/database.key"
  grep -qx "protector=$DOCGEN_SMOKE_KEY_PROTECTION" "$key_file" 2>/dev/null \
    || fail "database key not protected by $DOCGEN_SMOKE_KEY_PROTECTION ($(sed -n 2p "$key_file" 2>/dev/null || echo "no key file"))"
fi

engine_alive() {
  if command -v tasklist >/dev/null 2>&1; then
    grep -q " $pid " <<<"$(tasklist //FI "PID eq $pid" //NH 2>/dev/null)"
  else
    kill -0 "$pid" 2>/dev/null
  fi
}
# The application stops the engine before exiting; allow a few seconds for the OS to reap it.
i=0
while engine_alive; do
  i=$((i + 1))
  [[ "$i" -le 20 ]] || fail "engine process $pid still running after the application exited"
  sleep 0.5
done
echo "smoke test passed: window shown, engine $pid answered and stopped, application exited cleanly"
