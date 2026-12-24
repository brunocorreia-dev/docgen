package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import io.github.brunocorreiadev.docgen.backend.platform.WindowsPrograms;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** Where the engine executable comes from: a development command, or the packaged engine. */
final class EngineCommand {

  static final String EXECUTABLE = "docgen-engine";

  private EngineCommand() {}

  /**
   * @param environment the variables by name, for the {@code PATH} of Windows
   */
  static Optional<List<String>> resolve(
      EngineProperties properties, OperatingSystem os, UnaryOperator<String> environment) {
    if (!properties.command().isEmpty()) {
      return Optional.of(withAbsoluteProgram(properties.command(), os, environment));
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
   * here: it means the folder in which the user wrote it. The system finds a bare name in the
   * {@code PATH}, except on Windows, where DocGen does it. One that is not there is kept, and
   * {@link #requireFound} reports it.
   */
  private static List<String> withAbsoluteProgram(
      List<String> command, OperatingSystem os, UnaryOperator<String> environment) {
    boolean windows = os == OperatingSystem.WINDOWS;
    // On Windows, Java also starts a program written in quotes.
    String name =
        windows ? command.getFirst().replaceFirst("^\"(.*)\"$", "$1") : command.getFirst();
    try {
      Path program = Path.of(name);
      // C:python has a root and no folder, but it is a relative path too.
      if (program.getRoot() != null || program.getNameCount() > 1) {
        return withProgram(
            command, program.isAbsolute() ? program : program.toAbsolutePath().normalize());
      }
      return windows
          ? WindowsPrograms.find(name, environment)
              .map(found -> withProgram(command, found))
              .orElse(command)
          : command;
    } catch (InvalidPathException e) {
      return command; // Not a path here; the start reports that the program was not found.
    }
  }

  private static List<String> withProgram(List<String> command, Path program) {
    List<String> line = new ArrayList<>(command);
    line.set(0, program.toString());
    return List.copyOf(line);
  }

  /**
   * Fails the start of a program that {@link #resolve} did not find. Windows would go on to look
   * for it outside the {@code PATH}, in folders such as the one DocGen was started in.
   */
  static void requireFound(List<String> command, OperatingSystem os) throws IOException {
    String program = command.getFirst();
    if (os == OperatingSystem.WINDOWS && !isAbsolute(program)) {
      throw new IOException("Cannot run program \"" + program + "\": not found in the PATH");
    }
  }

  private static boolean isAbsolute(String program) {
    try {
      return Path.of(program).isAbsolute();
    } catch (InvalidPathException e) {
      return false;
    }
  }
}
