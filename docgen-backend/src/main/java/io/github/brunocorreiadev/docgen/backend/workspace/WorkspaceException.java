package io.github.brunocorreiadev.docgen.backend.workspace;

import java.util.Objects;

/** A project request the workspace refused, with the reason the UI can show. */
public final class WorkspaceException extends RuntimeException {

  /** Stable reasons: the UI maps each value to a message. */
  public enum Reason {
    PROJECT_NOT_FOUND,
    INVALID_NAME,
    REPOSITORY_ALREADY_REGISTERED
  }

  private final Reason reason;

  WorkspaceException(Reason reason, String detail) {
    super(reason + ": " + detail);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
