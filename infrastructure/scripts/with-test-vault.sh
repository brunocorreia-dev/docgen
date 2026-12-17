#!/usr/bin/env bash
# Runs a command with a system key vault that a test may write to (ADR 0009), and with
# DOCGEN_VAULT_TESTS=1, so SystemVaultTest runs against the real vault instead of skipping.
#
#   Linux:   a private D-Bus session bus with its own GNOME Keyring, whose login keyring is
#            created unlocked in a temporary directory. The user's own keyring and bus are not
#            touched, so this also works on a developer's desktop.
#   macOS:   a temporary keychain, unlocked and made the default and first in the search list
#            for the duration of the command, then removed. CI only: it changes the user's
#            default keychain while it runs.
#   Windows: the command runs as is; DPAPI needs no set-up.
#
# Usage: infrastructure/scripts/with-test-vault.sh COMMAND [ARG...]
# Requires on Linux: dbus-run-session (dbus-bin), gnome-keyring-daemon and libsecret-1-0.
set -euo pipefail

[[ $# -gt 0 ]] || { echo "usage: $0 COMMAND [ARG...]" >&2; exit 64; }
export DOCGEN_VAULT_TESTS=1
password="docgen-test-vault"

case "$(uname -s)" in
  Linux*)
    if [[ -z "${DOCGEN_TEST_VAULT_BUS:-}" ]]; then
      # Start over inside a new session bus; dbus-run-session ends it when the command exits.
      exec dbus-run-session -- env DOCGEN_TEST_VAULT_BUS=1 "$0" "$@"
    fi
    work="$(mktemp -d)"
    trap 'rm -rf "$work"' EXIT
    mkdir -m 700 "$work/run" "$work/data"
    # The daemon keeps its keyrings under XDG_DATA_HOME and its control socket under
    # XDG_RUNTIME_DIR: both point at the temporary directory, so a keyring daemon the user may
    # already run is neither reached nor unlocked. --unlock reads the password of the login
    # keyring from stdin and creates that keyring if it does not exist.
    printf '%s' "$password" \
      | XDG_DATA_HOME="$work/data" XDG_RUNTIME_DIR="$work/run" \
        gnome-keyring-daemon --unlock --components=secrets >/dev/null
    "$@"
    ;;
  Darwin*)
    [[ "${CI:-}" == true ]] || {
      echo "$0 changes the default keychain while it runs and is meant for CI (CI=true)." >&2
      echo "On a Mac, run the tests with DOCGEN_VAULT_TESTS=1 against the login keychain." >&2
      exit 2
    }
    work="$(mktemp -d)"
    keychain="$work/docgen-test.keychain-db"
    previous_default="$(security default-keychain -d user | sed 's/^[[:space:]]*"//; s/"[[:space:]]*$//')"
    previous_list=()
    while IFS= read -r line; do
      line="$(printf '%s' "$line" | sed 's/^[[:space:]]*"//; s/"[[:space:]]*$//')"
      [[ -n "$line" ]] && previous_list+=("$line")
    done < <(security list-keychains -d user)
    restore() {
      security default-keychain -d user -s "$previous_default" || true
      security list-keychains -d user -s ${previous_list[@]+"${previous_list[@]}"} || true
      security delete-keychain "$keychain" || true
      rm -rf "$work"
    }
    trap restore EXIT
    security create-keychain -p "$password" "$keychain"
    # No -l, -u or -t: the keychain does not lock on sleep or after a timeout.
    security set-keychain-settings "$keychain"
    security unlock-keychain -p "$password" "$keychain"
    security list-keychains -d user -s "$keychain" ${previous_list[@]+"${previous_list[@]}"}
    security default-keychain -d user -s "$keychain"
    "$@"
    ;;
  *)
    "$@"
    ;;
esac
