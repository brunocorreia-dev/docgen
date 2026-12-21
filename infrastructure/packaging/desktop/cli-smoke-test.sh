#!/usr/bin/env bash
# Smoke test of the packaged command line, the docgen-cli launcher (D-43, B2-T11). With the
# package's own runtime, jars and engine, it checks that:
#   - `--version` answers without starting the Core: the data directory stays empty;
#   - a link named docgen that points at the launcher works, which is how users put the command
#     on their PATH (Linux and macOS; docs/cli/README.md);
#   - `project add` and `project list` open the database (H2 and Flyway in the jlink runtime);
#   - `status` starts the packaged engine, reports it UP, and leaves no engine process behind;
#   - `analyze` sends a project through the packaged engine, with its fake model, and the secret
#     in the project's .env stays out of what it sends (the file guardian, ADR 0008).
#
# Usage: infrastructure/packaging/desktop/cli-smoke-test.sh [APP_IMAGE_DIR | LAUNCHER]
#   default: docgen-desktop/target/package/app-image
#   LAUNCHER: path of an installed CLI launcher, e.g. /opt/docgen/bin/docgen-cli
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
image="${1:-$repo_root/docgen-desktop/target/package/app-image}"

case "$(uname -s)" in
  Linux*) os=linux; relative="DocGen/bin/docgen-cli"; app_from_bin="../lib/app" ;;
  Darwin*) os=mac; relative="DocGen.app/Contents/MacOS/docgen-cli"; app_from_bin="../app" ;;
  MINGW* | MSYS* | CYGWIN*) os=windows; relative="DocGen/docgen-cli.exe"; app_from_bin="app" ;;
  *) echo "unsupported OS" >&2; exit 1 ;;
esac
if [[ -f "$image" ]]; then
  launcher="$image"
else
  launcher="$image/$relative"
fi
[[ -x "$launcher" ]] || { echo "launcher not found: $launcher" >&2; exit 1; }
app_dir="$(cd "$(dirname "$launcher")/$app_from_bin" && pwd)"
engine="$app_dir/engine/docgen-engine"
[[ "$os" == windows ]] && engine="$engine.exe"
[[ -x "$engine" ]] || { echo "packaged engine not found: $engine" >&2; exit 1; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
data_dir="$work/data"
mkdir -p "$data_dir"

# Paths handed to the launcher: Windows programs need Windows paths.
native() {
  if command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi
}
export JAVA_TOOL_OPTIONS="-Ddocgen.data-dir=$(native "$data_dir") ${JAVA_TOOL_OPTIONS:-}"

# macOS has no GNU timeout by default; run without a limit there (the CI job has its own).
limit=()
if command -v timeout >/dev/null 2>&1; then
  limit=(timeout 180)
elif command -v gtimeout >/dev/null 2>&1; then
  limit=(gtimeout 180)
fi

step=""
fail() {
  echo "CLI smoke test failed at '$step': $1" >&2
  [[ -f "$work/out" ]] && { echo "--- stdout" >&2; tail -n 40 "$work/out" >&2; }
  [[ -f "$work/err" ]] && { echo "--- stderr" >&2; tail -n 40 "$work/err" >&2; }
  [[ -f "$data_dir/logs/docgen.log" ]] && {
    echo "--- log" >&2
    tail -n 40 "$data_dir/logs/docgen.log" >&2
  }
  exit 1
}
# run LABEL COMMAND...: its output lands in $work/out and $work/err, its exit status in $status.
run() {
  step="$1"
  shift
  set +e
  ${limit[@]+"${limit[@]}"} "$@" >"$work/out" 2>"$work/err"
  status=$?
  set -e
  echo "$step: exit $status"
}
# The JSON output, without white space, so a field can be matched whatever the indentation.
# Matched with `grep -q PATTERN <<<"$(compact)"`, not through a pipe: under pipefail, grep -q
# can exit at the first match while the writer still writes, and the writer's SIGPIPE would
# fail a step that passed.
compact() { tr -d ' \r\n\t' <"$work/out"; }

# 1. --version, without the Core.
run "docgen-cli --version" "$launcher" --version
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -Eq '^docgen [0-9]+\.[0-9]+\.[0-9]+' <<<"$(head -n 1 "$work/out")" || fail "no version line"
version_file="$repo_root/docgen-desktop/target/package/app-version"
if [[ -f "$version_file" ]]; then
  grep -qx "docgen $(cat "$version_file")" <<<"$(head -n 1 "$work/out")" || fail "version differs"
fi
[[ -z "$(ls -A "$data_dir")" ]] || fail "--version wrote to the data directory"

# 2. The command as users type it: a link named docgen on the PATH.
if [[ "$os" != windows ]]; then
  mkdir -p "$work/bin"
  ln -s "$launcher" "$work/bin/docgen"
  run "docgen --help (through a link)" env PATH="$work/bin:$PATH" docgen --help
  [[ "$status" -eq 0 ]] || fail "exit status $status"
  grep -q "Usage: docgen" "$work/out" || fail "no usage through the link"
fi

# A small Node project with a secret in .env, which the file guardian must keep back.
repository="$work/sample"
mkdir -p "$repository/src"
printf '{"name":"sample","dependencies":{"express":"^4.19.0"}}\n' >"$repository/package.json"
printf 'const express = require("express");\nexpress().listen(3000);\n' >"$repository/src/app.js"
secret="DOCGEN_SMOKE_SECRET_7f3a"
printf 'API_TOKEN=%s\n' "$secret" >"$repository/.env"

# 3. The database.
run "docgen-cli project add" "$launcher" project add "$(native "$repository")"
[[ "$status" -eq 0 ]] || fail "exit status $status"
run "docgen-cli project list" "$launcher" project list -o json
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -q '"name":"sample"' <<<"$(compact)" || fail "project not listed"

# 4. The packaged engine, found through -Ddocgen.engine.directory=$APPDIR/engine.
run "docgen-cli status" "$launcher" status -o json
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -q '"name":"engine","state":"UP"' <<<"$(compact)" || fail "engine not UP"
log="$data_dir/logs/docgen.log"
pid="$(sed -n 's/.*Engine .* available on .*pid \([0-9][0-9]*\)).*/\1/p' "$log" | tail -n 1)"
[[ -n "$pid" ]] || fail "engine pid not logged"
engine_alive() {
  if command -v tasklist >/dev/null 2>&1; then
    grep -q " $pid " <<<"$(tasklist //FI "PID eq $pid" //NH 2>/dev/null)"
  else
    kill -0 "$pid" 2>/dev/null
  fi
}
# The CLI stops the engine before exiting; allow a few seconds for the OS to reap it.
for _ in 1 2 3 4 5 6 7 8 9 10; do
  engine_alive || break
  sleep 1
done
! engine_alive || fail "engine process $pid still running after the command"

# 5. An analysis through the packaged engine, with its fake model instead of Ollama.
run "docgen-cli analyze" env DOCGEN_ENGINE_COMMAND="$(native "$engine"),--fake-provider" \
  "$launcher" analyze "$(native "$repository")" --model fake-model -o json
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -q '"path":"src/app.js"' <<<"$(compact)" || fail "src/app.js not among the files sent"
grep -q '"path":".env"' <<<"$(compact)" || fail ".env not among the excluded files"
! grep -q "$secret" "$work/out" "$log" || fail "the secret left the project"

echo "CLI smoke test passed: $launcher"
