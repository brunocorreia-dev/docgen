package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Where the engine executable comes from: a development command, or the packaged engine. */
final class EngineCommand {

  static final String EXECUTABLE = "docgen-engine";

  private EngineCommand() {}

  static Optional<List<String>> resolve(EngineProperties properties, OperatingSystem os) {
    if (!properties.command().isEmpty()) {
      return Optional.of(withAbsoluteProgram(properties.command()));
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

  /**
   * The engine runs in a folder of DocGen's own, so a relative path to the program is resolved
   * here: it means the folder in which the user wrote it. A bare name is found in the {@code PATH}.
   */
  private static List<String> withAbsoluteProgram(List<String> command) {
    try {
      Path program = Path.of(command.getFirst());
      if (program.isAbsolute() || program.getNameCount() == 1) {
        return command;
      }
      List<String> absolute = new ArrayList<>(command);
      absolute.set(0, program.toAbsolutePath().normalize().toString());
      return List.copyOf(absolute);
    } catch (InvalidPathException e) {
      return command; // Not a path here; the start reports that the program was not found.
    }
  }
}
