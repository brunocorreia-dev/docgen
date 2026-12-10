package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Where the engine executable comes from: a development command, or the packaged engine. */
final class EngineCommand {

  static final String EXECUTABLE = "docgen-engine";

  private EngineCommand() {}

  static Optional<List<String>> resolve(EngineProperties properties, OperatingSystem os) {
    if (!properties.command().isEmpty()) {
      return Optional.of(properties.command());
    }
    if (properties.directory() == null) {
      return Optional.empty();
    }
    Path executable =
        properties
            .directory()
            .resolve(os == OperatingSystem.WINDOWS ? EXECUTABLE + ".exe" : EXECUTABLE);
    return Files.isRegularFile(executable)
        ? Optional.of(List.of(executable.toAbsolutePath().toString()))
        : Optional.empty();
  }
}
