package io.github.brunocorreiadev.docgen.cli.doctor;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import io.github.brunocorreiadev.docgen.backend.platform.WindowsPrograms;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/** Finds programs of this machine without running them. */
final class Programs {

  private final OperatingSystem system;
  private final UnaryOperator<String> environment;
  private final Path home;

  Programs(OperatingSystem system, UnaryOperator<String> environment, Path home) {
    this.system = system;
    this.environment = environment;
    this.home = home;
  }

  /**
   * Reads variables by name. Windows writes the PATH as {@code Path} and does not tell the two
   * apart, but a copy of the environment does.
   */
  static UnaryOperator<String> variables(Map<String, String> environment, OperatingSystem system) {
    if (system != OperatingSystem.WINDOWS) {
      return environment::get;
    }
    return name ->
        environment.entrySet().stream()
            .filter(variable -> variable.getKey().equalsIgnoreCase(name))
            .map(Map.Entry::getValue)
            .findFirst()
            .orElse(null);
  }

  /** The program that a name typed in a terminal runs, by the folders of the PATH. */
  Optional<Path> onPath(String name) {
    if (system == OperatingSystem.WINDOWS) {
      return WindowsPrograms.find(name, environment);
    }
    String path = environment.apply("PATH");
    return Stream.of((path == null ? "" : path).split(":"))
        .flatMap(entry -> folder(entry).stream())
        .map(folder -> folder.resolve(name))
        .filter(Programs::isProgram)
        .findFirst();
  }

  /** Ollama, on the PATH or where its installer puts it. */
  Optional<Path> ollama() {
    Optional<Path> found = onPath("ollama");
    if (found.isPresent()) {
      return found;
    }
    Stream<Path> usual =
        switch (system) {
          case WINDOWS ->
              folder(environment.apply("LOCALAPPDATA")).stream()
                  .map(
                      folder -> folder.resolve("Programs").resolve("Ollama").resolve("ollama.exe"));
          case MACOS ->
              Stream.of(
                  Path.of("/Applications/Ollama.app"),
                  home.resolve("Applications/Ollama.app"),
                  Path.of("/opt/homebrew/bin/ollama"),
                  Path.of("/usr/local/bin/ollama"));
          case LINUX -> Stream.of(Path.of("/usr/local/bin/ollama"), Path.of("/usr/bin/ollama"));
        };
    return usual.filter(Files::exists).findFirst();
  }

  private static boolean isProgram(Path file) {
    return Files.isRegularFile(file) && Files.isExecutable(file);
  }

  /** Nothing for an empty or relative entry: it is another folder each time. */
  private static Optional<Path> folder(String entry) {
    if (entry == null || entry.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(Path.of(entry)).filter(Path::isAbsolute);
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }
}
