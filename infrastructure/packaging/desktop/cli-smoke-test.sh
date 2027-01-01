#!/usr/bin/env bash
# Smoke test of the packaged command line, the docgen-cli launcher (D-43, B2-T11). With the
# package's own runtime, jars and engine, it checks that:
#   - `--version` answers without starting the Core: the data directory stays empty;
#   - the command as users type it works: a link named docgen that points at the launcher on Linux
#     and macOS, the package's bin folder on Windows (docs/cli/README.md); what they type arrives
#     as they typed it;
#   - `doctor` finds every file of the package as it was packaged;
#   - `project add` and `project list` open the database (H2 and Flyway in the jlink runtime);
#   - `status` starts the packaged engine, reports it UP, and leaves no engine process behind;
#   - `analyze` sends a project through the packaged engine, with its fake model, and the secret
#     in the project's .env stays out of what it sends (the file guardian, ADR 0008);
#   - `serve` runs the API, other commands send their work to it (D-30), and once it stops the
#     commands open the database again. On Linux and macOS SIGTERM stops it and it removes its
#     discovery file; on Windows it is killed, so this checks that the file left behind is
#     removed by the next command;
#   - `serve --stop` stops it on every system, without a signal.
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
server_pid=""
cleanup() {
  # A failed step must not leave the server of step 6 running.
  if [[ -n "$server_pid" ]]; then
    if [[ "$os" == windows ]]; then
      taskkill //F //PID "$server_pid" >/dev/null 2>&1 || true
    else
      kill -9 "$server_pid" 2>/dev/null || true
    fi
  fi
  rm -rf "$work"
}
trap cleanup EXIT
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

# 2. The command as users type it, docgen on the PATH.
if [[ "$os" == windows ]]; then
  commands="$(cd "$(dirname "$launcher")" && pwd)/bin"
else
  commands="$work/bin"
  mkdir -p "$commands"
  ln -s "$launcher" "$commands/docgen"
fi
run "docgen --help (on the PATH)" env PATH="$commands:$PATH" docgen --help
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -q "Usage: docgen" "$work/out" || fail "no usage"
# What a shell, a wrapper script or the launcher itself would read again: two characters of
# Japanese, which most code pages do not have, quotes, and a backslash at the end. The message
# repeats what arrived, in JSON, which writes as an escape what the output cannot carry. The
# database opens here for the first time.
japanese=$'\xe6\x97\xa5\xe6\x9c\xac'
run "docgen project summary (special characters)" env PATH="$commands:$PATH" \
  docgen project summary "$japanese "'R&D "50%" %PATH% ^ <a|b> C:\a b\' -o json
[[ "$status" -eq 3 ]] || fail "exit status $status, expected 3"
arrived=' R&D \"50%\" %PATH% ^ <a|b> C:\\a b\\'
grep -qF -e "$japanese$arrived" -e "\\u65E5\\u672C$arrived" "$work/err" ||
  fail "the argument changed on the way"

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

# The files of the package are the ones that were packaged. Without Ollama, doctor may end with a
# warning about AI, and that is not a failure of this test.
run "docgen-cli doctor" "$launcher" doctor -o json
[[ "$status" -eq 0 || "$status" -eq 5 ]] || fail "exit status $status"
grep -q '"id":"installation",[^}]*"state":"OK"' <<<"$(compact)" || fail "the package changed"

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

# 6. The local server, and the same commands as its clients.
start_server() {
  step="docgen-cli serve"
  : >"$work/serve.out"
  "$launcher" serve --port 0 -o json >"$work/serve.out" 2>"$work/serve.err" &
  serve_job=$!
  for _ in $(seq 1 120); do
    grep -q '^{' "$work/serve.out" 2>/dev/null && break
    kill -0 "$serve_job" 2>/dev/null || break
    sleep 1
  done
  ready="$(grep -m 1 '^{' "$work/serve.out" | tr -d ' \r')" || {
    cp "$work/serve.err" "$work/err"
    fail "the server did not become ready"
  }
  # The PID the server reports is the JVM's; on Windows it differs from the shell's job.
  server_pid="$(sed -n 's/.*"pid":\([0-9][0-9]*\).*/\1/p' <<<"$ready")"
  url="$(sed -n 's/.*"url":"\([^"]*\)".*/\1/p' <<<"$ready")"
  [[ -n "$server_pid" && -n "$url" ]] || fail "unexpected ready line: $ready"
  echo "$step: ready at $url (PID $server_pid)"
  [[ -f "$data_dir/runtime/server.json" ]] || fail "no discovery file"
}
start_server
! grep -q '"token"' "$work/serve.out" || fail "the token reached standard output"

run "docgen-cli project list (client)" "$launcher" project list -o json
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -q '"name":"sample"' <<<"$(compact)" || fail "project not listed by the server"
run "docgen-cli status (client)" "$launcher" status
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -q "$url" "$work/out" || fail "status did not go through the server"
run "docgen-cli init (refused while serving)" "$launcher" init -o json
[[ "$status" -eq 4 ]] || fail "exit status $status, expected 4"
grep -q SERVER_RUNNING "$work/err" || fail "no SERVER_RUNNING"

step="stop the server"
if [[ "$os" == windows ]]; then
  # Git Bash cannot send Ctrl+C to a native program: kill it, as a crash would.
  taskkill //F //PID "$server_pid" >/dev/null
  wait "$serve_job" || true
  [[ -f "$data_dir/runtime/server.json" ]] || fail "a killed server cannot remove its file"
else
  # SIGTERM, as kill and service managers send it. Not SIGINT: a job that a script starts in the
  # background ignores SIGINT (POSIX), and the JVM keeps a signal ignored that was ignored at its
  # start, so a SIGINT here would never arrive. Both run the same shutdown hook.
  kill -TERM "$server_pid"
  set +e
  wait "$serve_job"
  serve_status=$?
  set -e
  [[ "$serve_status" -eq 143 ]] || fail "serve exited $serve_status after SIGTERM, expected 143"
  [[ ! -f "$data_dir/runtime/server.json" ]] || fail "the server left its discovery file"
fi
server_pid=""

run "docgen-cli project list (after the server)" "$launcher" project list -o json
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -q '"name":"sample"' <<<"$(compact)" || fail "project not listed"
[[ ! -f "$data_dir/runtime/server.json" ]] || fail "the stale discovery file is still there"

# 7. The same stop on every system: the server ends by itself when another terminal asks.
start_server
run "docgen-cli serve --stop" "$launcher" serve --stop -o json
[[ "$status" -eq 0 ]] || fail "exit status $status"
grep -q "\"stopped\":true.*\"pid\":$server_pid" <<<"$(compact)" || fail "another answer"
set +e
wait "$serve_job"
serve_status=$?
set -e
server_pid=""
[[ "$serve_status" -eq 0 ]] || fail "serve exited $serve_status after --stop, expected 0"
[[ ! -f "$data_dir/runtime/server.json" ]] || fail "the server left its discovery file"

echo "CLI smoke test passed: $launcher"
