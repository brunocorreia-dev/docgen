package io.github.brunocorreiadev.docgen.backend.commands;

import java.util.Objects;

/** A request about commands the Core refused, with a stable reason. */
public final class CommandException extends RuntimeException {

  /** Stable reasons, mapped to the contract's error codes and the CLI's exit codes. */
  public enum Reason {
    COMMAND_NOT_FOUND,
    /** The name, the line or the timeout is not valid. */
    INVALID_COMMAND,
    TOO_MANY_COMMANDS
  }

  private final Reason reason;
  private final String detail;

  CommandException(Reason reason, String detail) {
    super(reason + ": " + detail);
    this.reason = Objects.requireNonNull(reason, "reason");
    this.detail = detail;
  }

  public Reason reason() {
    return reason;
  }

  /** The message without the reason. */
  public String detail() {
    return detail;
  }
}
