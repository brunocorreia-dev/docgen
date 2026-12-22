package io.github.brunocorreiadev.docgen.backend.commands;

import java.util.Locale;
import java.util.Set;

/**
 * The environment variables a command receives: what a build needs to find its tools, and nothing
 * else (T-52). A terminal often holds {@code GITHUB_TOKEN}, cloud keys or a proxy with a password;
 * the code a command runs may have been written by a model, and must not find them.
 */
final class CommandEnvironment {

  private static final Set<String> ALLOWED =
      Set.of(
          // Who and where
          "PATH",
          "HOME",
          "USER",
          "LOGNAME",
          "LANG",
          "LANGUAGE",
          "TZ",
          "TMPDIR",
          "TMP",
          "TEMP",
          // Where build tools live
          "JAVA_HOME",
          "MAVEN_HOME",
          "M2_HOME",
          "GRADLE_HOME",
          "GRADLE_USER_HOME",
          "SDKMAN_DIR",
          "NVM_DIR",
          "PNPM_HOME",
          "PYENV_ROOT",
          "VIRTUAL_ENV",
          "CARGO_HOME",
          "RUSTUP_HOME",
          "GOPATH",
          "GOROOT",
          "DOTNET_ROOT",
          "ANDROID_HOME",
          // Without these, programs do not start on Windows
          "SYSTEMROOT",
          "SYSTEMDRIVE",
          "WINDIR",
          "COMSPEC",
          "PATHEXT",
          "USERNAME",
          "USERPROFILE",
          "HOMEDRIVE",
          "HOMEPATH",
          "APPDATA",
          "LOCALAPPDATA",
          "PROGRAMDATA",
          "PROGRAMFILES",
          "PROGRAMFILES(X86)",
          "NUMBER_OF_PROCESSORS",
          "PROCESSOR_ARCHITECTURE");

  private CommandEnvironment() {}

  static boolean isAllowed(String variable) {
    String name = variable.toUpperCase(Locale.ROOT);
    return ALLOWED.contains(name) || name.startsWith("LC_");
  }
}
