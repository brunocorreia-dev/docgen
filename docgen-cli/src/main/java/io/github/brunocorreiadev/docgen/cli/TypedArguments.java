package io.github.brunocorreiadev.docgen.cli;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * What was typed, which the Windows launchers of the package can change on the way.
 *
 * <p>A launcher made by jpackage starts itself a second time, and DocGen runs in that second
 * process. It writes the arguments again without protecting quotes and backslashes: {@code "add
 * \"dark mode\" now"} arrives as {@code add dark} and {@code mode now}, and an empty argument is
 * gone. Then it turns them into the code page of the system, where many characters do not exist. A
 * plan would be made, or a command declared, other than the one typed, and nobody would know.
 *
 * <p>The first process waits for the second, so what was typed can be read from it.
 */
final class TypedArguments {

  private TypedArguments() {}

  /** The arguments as typed; the received ones when no launcher of the Windows package ran. */
  static String[] of(String... received) {
    if (OperatingSystem.current() != OperatingSystem.WINDOWS
        || System.getProperty("jpackage.app-path") == null) {
      return received;
    }
    try {
      WindowsProcesses processes = new WindowsProcesses();
      ProcessHandle self = ProcessHandle.current();
      Optional<String> program = self.info().command();
      Optional<String> launcher =
          self.parent()
              .filter(parent -> program.isPresent() && program.equals(parent.info().command()))
              .flatMap(parent -> processes.commandLine(parent.pid()));
      return processes
          .commandLine(self.pid())
          .map(own -> typed(own, launcher, processes::split))
          .map(typed -> typed.toArray(String[]::new))
          .orElse(received);
    } catch (RuntimeException | LinkageError e) {
      // Windows did not let the processes be read: what arrived is still there.
      return received;
    }
  }

  /**
   * @param own the command line of the process DocGen runs in
   * @param launcher the command line of its parent, when that is the same program
   * @param split how Windows splits a command line; the first part is the program
   */
  static List<String> typed(
      String own, Optional<String> launcher, Function<String, List<String>> split) {
    List<String> arrived = arguments(own, split);
    // Only the launcher that wrote this command line knows what was typed. The parent can also be
    // another run of DocGen, one that runs a command of a project: then its line gives another one.
    return launcher
        .map(line -> arguments(line, split))
        .filter(typed -> arguments(asTheLauncherWrites(typed), split).equals(arrived))
        .orElse(arrived);
  }

  private static List<String> arguments(String line, Function<String, List<String>> split) {
    List<String> parts = split.apply(line);
    return parts.subList(Math.min(1, parts.size()), parts.size());
  }

  /** The command line of the second process, as {@code Executor.cpp} of jpackage writes it. */
  static String asTheLauncherWrites(List<String> typed) {
    List<String> parts = new ArrayList<>();
    parts.add("docgen");
    for (String argument : typed) {
      boolean inQuotes =
          argument.length() > 1 && argument.startsWith("\"") && argument.endsWith("\"");
      boolean apart = argument.indexOf(' ') >= 0 || argument.indexOf('\t') >= 0;
      parts.add(apart && !inQuotes ? '"' + argument + '"' : argument);
    }
    return String.join(" ", parts);
  }
}
