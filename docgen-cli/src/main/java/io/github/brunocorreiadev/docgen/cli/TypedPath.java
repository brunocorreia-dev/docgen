package io.github.brunocorreiadev.docgen.cli;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.TypeConversionException;

/**
 * A path as the user typed it, and why the system may not have it.
 *
 * <p>Windows PowerShell 5.1 puts quotes around an argument with spaces without looking at its last
 * character: {@code "C:\My Projects\"} arrives with a quote in the place of the backslash, and with
 * the arguments after it. No path on Windows has a quote.
 */
public final class TypedPath implements ITypeConverter<Path> {

  private static final String QUOTE =
      "Leave out the backslash at the end of the path: Windows PowerShell joins it to the quote"
          + " after it.";

  /** What to do about a path that the system does not have; empty when its name says it all. */
  public static Optional<String> hint(String typed) {
    return typed.indexOf('"') < 0 ? Optional.empty() : Optional.of(QUOTE);
  }

  /** For the options and parameters that are paths. */
  @Override
  public Path convert(String typed) {
    try {
      return Path.of(typed);
    } catch (InvalidPathException e) {
      throw new TypeConversionException("not a valid path: " + typed);
    }
  }
}
