package io.github.brunocorreiadev.docgen.backend.workspace;

import java.util.Objects;

/** A project request the workspace refused, with the reason the UI can show. */
public final class WorkspaceException extends RuntimeException {

  /** Stable reasons: the UI maps each value to a message. */
  public enum Reason {
    PROJECT_NOT_FOUND,
    INVALID_NAME,
    REPOSITORY_ALREADY_REGISTERED,
    /** A list query the Core cannot run: a bad cursor, limit or filter. */
    INVALID_QUERY,
    /** The project still has a task that is not over; cancel it before removing the project. */
    PROJECT_HAS_ACTIVE_TASKS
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
