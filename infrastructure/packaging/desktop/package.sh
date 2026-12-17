#!/usr/bin/env bash
# Packaging spike for the DocGen desktop application (EP01-T08, D-04, D-10).
#
# Builds, from the current checkout:
#   1. a jlink runtime that contains the JDK modules DocGen needs plus JavaFX;
#   2. the engine (docgen-ai) as a PyInstaller folder, through infrastructure/packaging/engine;
#   3. a jpackage app-image (DocGen launcher + runtime + application jars + engine);
#   4. optionally a native installer (deb/rpm, msi/exe, dmg/pkg).
#
# The engine goes into the application directory as engine/; the launcher passes its location
# with -Ddocgen.engine.directory=$APPDIR/engine, so the installed app starts it (EP03-T11).
# It is copied in after jpackage has built the app-image, and the installer is then built from
# that app-image: on macOS, jpackage re-signs every binary it is given, and codesign rejects the
# Python.framework layout that PyInstaller produces (see the packaging spike report).
#
# Usage: infrastructure/packaging/desktop/package.sh [--installer TYPE] [--skip-build]
#   --installer TYPE  also build an installer of this jpackage type
#   --skip-build      reuse docgen-desktop/target from an earlier ./mvnw install and
#                     docgen-ai/target/engine from an earlier engine build
#
# Output: docgen-desktop/target/package/{runtime,app-image,installer}
# Requires: JDK 21 with jlink and jpackage on PATH or in JAVA_HOME, and uv for the engine build.
# Runs under bash 3.2+ on Linux, macOS and Windows (Git Bash).
set -euo pipefail

installer_type=""
skip_build=false
while [[ $# -gt 0 ]]; do
  case "$1" in
    --installer) installer_type="${2:?--installer needs a type}"; shift 2 ;;
    --skip-build) skip_build=true; shift ;;
    *) echo "unknown argument: $1" >&2; exit 64 ;;
  esac
done

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
cd "$repo_root"

tool() {
  if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/$1" ]]; then
    echo "$JAVA_HOME/bin/$1"
  elif [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/$1.exe" ]]; then
    echo "$JAVA_HOME/bin/$1.exe"
  else
    command -v "$1"
  fi
}
JDEPS="$(tool jdeps)"
JLINK="$(tool jlink)"
JPACKAGE="$(tool jpackage)"

case "$(uname -s)" in
  Linux*) os=linux; path_sep=":" ;;
  Darwin*) os=mac; path_sep=":" ;;
  MINGW* | MSYS* | CYGWIN*) os=windows; path_sep=";" ;;
  *) echo "unsupported OS: $(uname -s)" >&2; exit 1 ;;
esac

mvnw="./mvnw"
[[ "$os" == windows ]] && mvnw="./mvnw.cmd"

if [[ "$skip_build" == false ]]; then
  "$mvnw" -B -ntp -DskipTests install
  "$repo_root/infrastructure/packaging/engine/build.sh"
fi
engine_build="docgen-ai/target/engine/docgen-engine"
if [[ ! -d "$engine_build" ]]; then
  echo "engine build not found: $engine_build (run without --skip-build)" >&2
  exit 1
fi

project_version="$("$mvnw" -B -ntp -q -pl docgen-desktop help:evaluate \
  -Dexpression=project.version -DforceStdout | tail -n 1 | tr -d '\r')"
# jpackage accepts only numeric versions (1 to 3 parts on Linux/Windows); drop "-SNAPSHOT".
app_version="${project_version%%-*}"
if [[ "$os" == mac && "$app_version" == 0.* ]]; then
  # macOS bundles reject a version whose first number is 0. Spike-only workaround, recorded in
  # the spike report; the real scheme is decided before the first release.
  app_version="1.${app_version#0.}"
fi

out="docgen-desktop/target/package"
rm -rf "$out"
mkdir -p "$out/lib" "$out/fx"

"$mvnw" -B -ntp -q -pl docgen-desktop dependency:copy-dependencies \
  -DincludeScope=runtime -DoutputDirectory="target/package/deps"
cp "docgen-desktop/target/docgen-desktop-${project_version}.jar" "$out/lib/docgen-desktop.jar"
for jar in "$out"/deps/*.jar; do
  name="$(basename "$jar")"
  case "$name" in
    javafx-*-linux.jar | javafx-*-mac.jar | javafx-*-mac-aarch64.jar | javafx-*-win.jar)
      cp "$jar" "$out/fx/" ;;          # platform jars: real JavaFX modules, go into the runtime
    javafx-*.jar) ;;                   # empty placeholder jars, not needed
    *) cp "$jar" "$out/lib/" ;;
  esac
done
rm -rf "$out/deps"
if ! ls "$out"/fx/javafx-controls-*.jar >/dev/null 2>&1; then
  echo "no platform JavaFX jars found for $os" >&2
  exit 1
fi

jdk_modules="$("$JDEPS" --print-module-deps --ignore-missing-deps --multi-release 21 \
  --class-path "$out/lib/*" "$out/lib/docgen-desktop.jar" | tail -n 1 | tr -d '\r')"
# javafx.controls: the UI (D-10). jdk.localedata: pt-BR formats. java.logging: JUL used by
# JavaFX. jdk.crypto.ec is deliberately absent: the Java side opens no TLS connection (D-01).
modules="${jdk_modules},java.logging,jdk.localedata,javafx.controls"
echo "runtime modules: $modules"

"$JLINK" \
  --module-path "$out/fx" \
  --add-modules "$modules" \
  --include-locales=en,pt \
  --strip-debug --no-header-files --no-man-pages \
  --output "$out/runtime"

identity=(
  --name DocGen
  --app-version "$app_version"
  --vendor "Bruno Correia"
  --description "Local-first software engineering assistant"
)
"$JPACKAGE" --type app-image --dest "$out/app-image" "${identity[@]}" \
  --runtime-image "$out/runtime" \
  --input "$out/lib" \
  --main-jar docgen-desktop.jar \
  --main-class io.github.brunocorreiadev.docgen.desktop.app.DocGenLauncher \
  --java-options '-Ddocgen.engine.directory=$APPDIR/engine'
# Literal $APPDIR above: the launcher replaces it with the application directory at start.

case "$os" in
  linux) image="$out/app-image/DocGen"; app_dir="$image/lib/app" ;;
  windows) image="$out/app-image/DocGen"; app_dir="$image/app" ;;
  mac) image="$out/app-image/DocGen.app"; app_dir="$image/Contents/app" ;;
esac
[[ -d "$app_dir" ]] || { echo "application directory not found: $app_dir" >&2; exit 1; }
cp -R "$engine_build" "$app_dir/engine"

if [[ -n "$installer_type" ]]; then
  extra=()
  case "$os" in
    linux)
      extra=(--linux-shortcut --linux-menu-group Development)
      # The Secret Service keeps the key that protects the database key (ADR 0009). DocGen loads
      # libsecret through JNA at run time, so jpackage cannot find it on its own.
      case "$installer_type" in
        deb) extra+=(--linux-package-deps libsecret-1-0) ;;
        rpm) extra+=(--linux-package-deps libsecret) ;;
      esac
      ;;
    # jpackage's default per-user folder, %LOCALAPPDATA%\DocGen, is DocGen's own data directory
    # (DataDirectory), so the app goes next to it. One level only: a nested folder such as
    # Programs\DocGen fails WiX validation, because the MSI never removes the parent folder.
    windows)
      extra=(--win-menu --win-shortcut --win-dir-chooser --win-per-user-install
        --install-dir DocGen-App) ;;
  esac
  "$JPACKAGE" --type "$installer_type" --dest "$out/installer" "${identity[@]}" \
    --app-image "$image" ${extra[@]+"${extra[@]}"}
  # Installers are not signed yet (D-22): a SHA-256 list lets users check what they downloaded.
  (
    cd "$out/installer"
    if command -v sha256sum >/dev/null 2>&1; then
      sha256sum -- * >SHA256SUMS.tmp
    else
      shasum -a 256 -- * >SHA256SUMS.tmp
    fi
    # Text mode markers differ between tools; keep the common "<hash>  <name>" form.
    sed 's/ \*/  /' SHA256SUMS.tmp >SHA256SUMS
    rm SHA256SUMS.tmp
    cat SHA256SUMS
  )
fi

du -sh "$out/runtime" "$out/app-image" ${installer_type:+"$out/installer"} || true
echo "package output: $out"
