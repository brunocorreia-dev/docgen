package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A task request the Core refused, with a stable reason. The reasons map one to one to the
 * contract's error codes (B4) and to the CLI's exit codes (B3-T6).
 */
public final class TaskException extends RuntimeException {

  /** Stable reasons. */
  public enum Reason {
    /** No task with this id. HTTP 404 {@code NOT_FOUND}. */
    TASK_NOT_FOUND,
    /** The task has no plan yet. HTTP 404 {@code NOT_FOUND}. */
    PLAN_NOT_FOUND,
    /** The task's state does not allow the request. HTTP 409 {@code INVALID_STATE}. */
    INVALID_STATE,
    /** The approval names a version the user did not see. HTTP 409 {@code APPROVAL_OUTDATED}. */
    APPROVAL_OUTDATED,
    /** Files changed since the last checkpoint. HTTP 409 {@code RESUME_CONFLICT}. */
    RESUME_CONFLICT,
    /** The project's repository cannot be read. HTTP 409 {@code REPOSITORY_UNAVAILABLE}. */
    REPOSITORY_UNAVAILABLE,
    /** A field is missing, too long or malformed. HTTP 400 {@code VALIDATION_FAILED}. */
    INVALID_INPUT
  }

  private final Reason reason;
  private final List<String> paths;

  TaskException(Reason reason, String detail) {
    this(reason, detail, List.of());
  }

  TaskException(Reason reason, String detail, List<String> paths) {
    super(reason + ": " + detail);
    this.reason = Objects.requireNonNull(reason, "reason");
    this.paths = List.copyOf(paths);
  }

  static TaskException notFound(UUID id) {
    return new TaskException(Reason.TASK_NOT_FOUND, String.valueOf(id));
  }

  static TaskException invalidState(UUID id, TaskState state, String why) {
    return new TaskException(Reason.INVALID_STATE, "task " + id + " is " + state + ", " + why);
  }

  public Reason reason() {
    return reason;
  }

  /** For {@link Reason#RESUME_CONFLICT}: the files that changed. Empty otherwise. */
  public List<String> paths() {
    return paths;
  }
}
