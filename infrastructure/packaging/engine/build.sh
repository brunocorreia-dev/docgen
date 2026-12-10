#!/usr/bin/env bash
# Packaging spike for the DocGen engine (EP03-T11, D-09): a PyInstaller one-folder build.
#
# Usage: infrastructure/packaging/engine/build.sh
# Output: docgen-ai/target/engine/docgen-engine/ with the executable docgen-engine(.exe)
# Requires: uv on PATH. Runs under bash 3.2+ on Linux, macOS and Windows (Git Bash).
#
# One folder, not one file: no extraction to a temporary directory at every start (faster start,
# nothing left behind if the process is killed) and fewer antivirus false positives on Windows.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
cd "$repo_root/docgen-ai"

out="target/engine"
rm -rf "$out"
uv sync --locked --group package

# uvicorn loads its protocol, loop and lifespan classes by name, which PyInstaller cannot see.
uv run --locked --group package pyinstaller \
  --noconfirm --clean --log-level WARN \
  --onedir --console --name docgen-engine \
  --distpath "$out" --workpath "$out/build" --specpath "$out/build" \
  --hidden-import uvicorn.protocols.http.h11_impl \
  --hidden-import uvicorn.loops.asyncio \
  --hidden-import uvicorn.lifespan.off \
  "$repo_root/infrastructure/packaging/engine/entry.py"

case "$(uname -s)" in
  MINGW* | MSYS* | CYGWIN*) executable="$out/docgen-engine/docgen-engine.exe" ;;
  *) executable="$out/docgen-engine/docgen-engine" ;;
esac
[[ -f "$executable" ]] || { echo "engine executable not found: $executable" >&2; exit 1; }
echo "engine: $executable"
echo "size: $(du -sh "$out/docgen-engine" | cut -f1)"
