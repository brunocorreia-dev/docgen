package io.github.brunocorreiadev.docgen.backend.files;

import java.util.Objects;

/** A path that cannot be used as a project's repository, with the reason the UI can show. */
public final class RepositoryPathException extends RuntimeException {

  /** Why the path was refused. Stable: the UI maps each value to a message. */
  public enum Problem {
    EMPTY,
    INVALID,
    RELATIVE,
    PARENT_SEGMENT,
    NOT_FOUND,
    NOT_A_DIRECTORY,
    NOT_READABLE,
    SENSITIVE_LOCATION,
    OVERLAPS_DATA_DIRECTORY
  }

  private final Problem problem;

  public RepositoryPathException(Problem problem, String path) {
    super(problem + ": " + path);
    this.problem = Objects.requireNonNull(problem, "problem");
  }

  public RepositoryPathException(Problem problem, String path, Throwable cause) {
    super(problem + ": " + path, cause);
    this.problem = Objects.requireNonNull(problem, "problem");
  }

  public Problem problem() {
    return problem;
  }
}
