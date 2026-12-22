package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.Objects;

/** A request about executions the Core refused, with a stable reason. */
public final class ExecutionException extends RuntimeException {

  /** Stable reasons, mapped to the contract's error codes and the CLI's exit codes. */
  public enum Reason {
    EXECUTION_NOT_FOUND,
    OPERATION_NOT_FOUND,
    /** The project does not allow DocGen to write into its repository. */
    WRITE_NOT_ALLOWED
  }

  private final Reason reason;

  ExecutionException(Reason reason, String detail) {
    super(reason + ": " + detail);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
