#!/usr/bin/env bash
# Packaging spike for the DocGen desktop application (EP01-T08, D-04, D-10).
#
# Builds, from the current checkout:
#   1. a jlink runtime that contains the JDK modules DocGen needs plus JavaFX;
#   2. the engine (docgen-ai) as a PyInstaller folder, through infrastructure/packaging/engine;
#   3. a jpackage app-image (DocGen launcher + runtime + application jars + engine), with a
#      second launcher, docgen-cli, for the command line (D-43);
#   4. the legal/ folder of the app: DocGen's license and the third-party notices of every jar
#      and Python distribution in the package (infrastructure/packaging/legal);
#   5. on Windows, bin/docgen.exe: the command line under its short name, for the PATH;
#   6. what `docgen doctor` compares the installation with: the SHA-256 of its files, and the
#      version, the commit and the time of the build;
#   7. optionally a native installer (deb/rpm, msi/exe, dmg/pkg).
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
# Output: docgen-desktop/target/package/{runtime,app-image,installer} and app-version, the
# version the installer carries.
#
# The CLI launcher is docgen-cli, not docgen: macOS and Windows file systems ignore case, so a
# docgen launcher (and its docgen.cfg) would overwrite DocGen. Users reach it as `docgen` through
# a link on their PATH on Linux and macOS, and through the bin folder on Windows
# (docs/cli/README.md).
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
jpackage_version="$app_version"
if [[ "$os" == mac && "$app_version" == 0.* ]]; then
  # jpackage on macOS refuses a version whose first number is 0, which macOS itself accepts. It
  # gets a stand-in; the app's Info.plist and the .dmg name get the real version below.
  jpackage_version="1.${app_version#0.}"
fi

out="docgen-desktop/target/package"
rm -rf "$out"
mkdir -p "$out/lib" "$out/fx"

"$mvnw" -B -ntp -q -pl docgen-desktop dependency:copy-dependencies \
  -DincludeScope=runtime -DoutputDirectory="target/package/deps"
cp "docgen-desktop/target/docgen-desktop-${project_version}.jar" "$out/lib/docgen-desktop.jar"
cp "docgen-cli/target/docgen-cli-${project_version}.jar" "$out/lib/docgen-cli.jar"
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
# The CLI's own dependencies (picocli), which its Maven build copied to docgen-cli/target/lib.
# Both launchers share one folder and one class path, so a jar the desktop already has is kept.
[[ -d docgen-cli/target/lib ]] || { echo "docgen-cli/target/lib not found" >&2; exit 1; }
for jar in docgen-cli/target/lib/*.jar; do
  name="$(basename "$jar")"
  [[ -f "$out/lib/$name" ]] || cp "$jar" "$out/lib/"
done
# Two versions of one library on the shared class path would shadow each other silently.
duplicates="$(ls "$out/lib" | sed -E 's/-[0-9][^-]*(-[^.]+)?\.jar$//' | sort | uniq -d)"
if [[ -n "$duplicates" ]]; then
  echo "more than one version of: $duplicates" >&2
  exit 1
fi

jdk_modules="$("$JDEPS" --print-module-deps --ignore-missing-deps --multi-release 21 \
  --class-path "$out/lib/*" "$out/lib/docgen-desktop.jar" "$out/lib/docgen-cli.jar" \
  | tail -n 1 | tr -d '\r')"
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

# The CLI launcher (D-43): a console program on Windows, and no menu entry or shortcut anywhere.
# The JVM prints its own warnings on standard output by default, which would corrupt the output
# of a command, the JSON one included: -Xlog sends them to standard error instead.
cat >"$out/docgen-cli.properties" <<'EOF'
main-jar=docgen-cli.jar
main-class=io.github.brunocorreiadev.docgen.cli.DocGenCli
description=DocGen command line
java-options=-Ddocgen.engine.directory=$APPDIR/engine -Xlog:disable -Xlog:all=warning:stderr
win-console=true
win-shortcut=false
win-menu=false
linux-shortcut=false
EOF

identity=(
  --name DocGen
  --app-version "$jpackage_version"
  --vendor "Bruno Correia"
  --description "Local-first software engineering assistant"
)
"$JPACKAGE" --type app-image --dest "$out/app-image" "${identity[@]}" \
  --runtime-image "$out/runtime" \
  --input "$out/lib" \
  --main-jar docgen-desktop.jar \
  --main-class io.github.brunocorreiadev.docgen.desktop.app.DocGenLauncher \
  --java-options '-Ddocgen.engine.directory=$APPDIR/engine' \
  --add-launcher "docgen-cli=$out/docgen-cli.properties"
# Literal $APPDIR above: the launcher replaces it with the application directory at start.

case "$os" in
  linux) image="$out/app-image/DocGen"; app_dir="$image/lib/app" ;;
  windows) image="$out/app-image/DocGen"; app_dir="$image/app" ;;
  mac) image="$out/app-image/DocGen.app"; app_dir="$image/Contents/app" ;;
esac
[[ -d "$app_dir" ]] || { echo "application directory not found: $app_dir" >&2; exit 1; }
cp -R "$engine_build" "$app_dir/engine"

# Third-party notices: the licenses of every jar (from a CycloneDX SBOM of the runtime
# dependencies of each launcher's module) and of every Python distribution PyInstaller bundled
# (read in the engine build environment). The script fails if a component's license is unknown.
# The CycloneDX version is the one the security workflow uses.
cyclonedx_version="2.9.3"
"$mvnw" -B -ntp -q -pl docgen-desktop,docgen-cli \
  "org.cyclonedx:cyclonedx-maven-plugin:${cyclonedx_version}:makeBom" \
  -DoutputFormat=json -DoutputName=bom-runtime -DincludeTestScope=false \
  -DincludeProvidedScope=false -DincludeSystemScope=false
UV_PROJECT_ENVIRONMENT="$repo_root/docgen-ai/target/engine-venv" \
  uv run --project docgen-ai --locked --no-dev --group package python -I \
  infrastructure/packaging/legal/third_party.py \
  --out "$app_dir/legal" --project-root . --version "$app_version" \
  --sbom docgen-desktop/target/bom-runtime.json docgen-cli/target/bom-runtime.json \
  --jars "$out/lib" "$out/fx" \
  --runtime "$out/runtime" --engine-build docgen-ai/target/engine/build/docgen-engine
[[ -f "$app_dir/legal/THIRD-PARTY-NOTICES.md" ]] || { echo "no third-party notices" >&2; exit 1; }

if [[ "$os" == windows ]]; then
  # The command as users type it. In the folder of DocGen.exe it could not exist, and that folder
  # on the PATH would make `docgen` open the desktop. A .cmd that calls docgen-cli.exe would do for
  # simple arguments only: cmd reads &, % and quotes of the request again, and Ctrl+C asks
  # "Terminate batch job?". So this is the same launcher, whose settings point at the runtime and
  # the jars of the folder above. $ROOTDIR is the launcher's folder.
  mkdir -p "$image/bin/app"
  cp "$image/docgen-cli.exe" "$image/bin/docgen.exe"
  {
    printf '[Application]\r\napp.runtime=$ROOTDIR\\..\\runtime\r\n'
    sed -e '/^\[Application\]/d' -e 's|\$APPDIR|$ROOTDIR\\..\\app|g' "$app_dir/docgen-cli.cfg"
  } >"$image/bin/app/docgen.cfg"
  if grep -qF '$APPDIR' "$image/bin/app/docgen.cfg"; then
    echo "bin/app/docgen.cfg still points at its own folder" >&2
    exit 1
  fi
  # A clean Windows has no Visual C++ runtime, and a machine that builds programs always has one.
  # The launchers need none. Java and the engine do, and must bring their own.
  for library in runtime/bin/{vcruntime140,vcruntime140_1,msvcp140}.dll \
    app/engine/_internal/vcruntime140.dll; do
    [[ -f "$image/$library" ]] || { echo "not in the package: $library" >&2; exit 1; }
  done
fi

# Which build this is. For a pull request the CI names the commit: what it checks out is a merge
# that nobody can check out later.
commit="${DOCGEN_BUILD_COMMIT:-$(git rev-parse HEAD 2>/dev/null || true)}"
{
  echo "version=$app_version"
  if [[ -n "$commit" ]]; then echo "commit=$commit"; fi
  echo "built-at=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
} >"$app_dir/docgen-build.properties"

# The jars, the engine and the notices: what an antivirus or an interrupted copy can take away.
# Not the launchers: they are outside this folder, and on macOS the signature changes them.
sha256=(sha256sum)
command -v sha256sum >/dev/null 2>&1 || sha256=(shasum -a 256)
# When jpackage makes the .dmg, it signs every program and every library again, so their hash
# cannot be known here. A dash takes its place: doctor then asks only for the file, and macOS
# checks its signature each time it loads it. The rule is the one of jpackage's signAppBundle.
signed_later=(-false)
[[ "$os" == mac ]] && signed_later=("(" -perm -100 -o -name "*.dylib" ")")
listed() { # the files of the list that match a condition of find, with a zero byte after each
  find . -maxdepth 1 -type f -name '*.jar' "$@" -print0
  find ./engine ./legal -type f "$@" -print0
}
(
  cd "$app_dir"
  {
    # Text mode markers differ between tools; keep the common "<hash>  <name>" form.
    listed ! "${signed_later[@]}" | xargs -0 "${sha256[@]}" | sed 's|^\([0-9a-f]*\) [ *]\./|\1  |'
    listed "${signed_later[@]}" | tr '\0' '\n' | sed 's|^\./|-  |'
  } >docgen-files.sha256
)
echo "$(grep -c . "$app_dir/docgen-files.sha256") files listed in docgen-files.sha256"

if [[ "$os" == mac ]]; then
  # The real version for Finder and "About", then a new ad hoc signature over the whole bundle:
  # the engine, the legal folder and the edited Info.plist came in after jpackage signed it, and
  # macOS reports a downloaded app whose signature no longer matches as damaged, with no way to
  # open it. PyInstaller signed the engine's binaries when it built them.
  plist="$image/Contents/Info.plist"
  /usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $app_version" \
    -c "Set :CFBundleVersion $app_version" "$plist"
  codesign --force --sign - --preserve-metadata=identifier,entitlements,flags,runtime "$image"
  codesign --verify --deep --strict --verbose=2 "$image"
fi
echo "$app_version" >"$out/app-version"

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
  if [[ "$jpackage_version" != "$app_version" ]]; then
    for file in "$out/installer"/*"$jpackage_version"*; do
      mv "$file" "${file/$jpackage_version/$app_version}"
    done
  fi
  # Installers are not signed yet (D-22): a SHA-256 list lets users check what they downloaded.
  (
    cd "$out/installer"
    "${sha256[@]}" -- * >SHA256SUMS.tmp
    sed 's/ \*/  /' SHA256SUMS.tmp >SHA256SUMS
    rm SHA256SUMS.tmp
    cat SHA256SUMS
  )
fi

du -sh "$out/runtime" "$out/app-image" ${installer_type:+"$out/installer"} || true
echo "package output: $out"
