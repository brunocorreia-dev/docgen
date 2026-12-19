package io.github.brunocorreiadev.docgen.cli;

import java.util.Objects;

/**
 * An expected failure of a command: the message is meant for the user, so no stack trace is shown
 * and nothing is logged as an error.
 */
public final class CliException extends RuntimeException {

  private final int exitCode;
  private final String code;
  private final String hint;

  /**
   * @param exitCode one of {@link ExitCodes}
   * @param code stable machine-readable code, the same vocabulary as the API's Problem codes
   * @param message what went wrong, in one sentence
   * @param hint what the user can do about it, or null
   */
  public CliException(int exitCode, String code, String message, String hint) {
    super(Objects.requireNonNull(message, "message"));
    this.exitCode = exitCode;
    this.code = Objects.requireNonNull(code, "code");
    this.hint = hint;
  }

  public static CliException notFound(String message, String hint) {
    return new CliException(ExitCodes.NOT_FOUND, "NOT_FOUND", message, hint);
  }

  public static CliException usage(String message, String hint) {
    return new CliException(ExitCodes.USAGE, "VALIDATION_FAILED", message, hint);
  }

  public int exitCode() {
    return exitCode;
  }

  public String code() {
    return code;
  }

  public String hint() {
    return hint;
  }
}
