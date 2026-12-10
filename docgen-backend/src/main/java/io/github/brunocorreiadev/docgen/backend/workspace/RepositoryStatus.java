package io.github.brunocorreiadev.docgen.backend.workspace;

/** Whether a project's repository can be used right now; checked each time a project is opened. */
public enum RepositoryStatus {
  AVAILABLE,
  /** Moved or deleted since the project was created. */
  MISSING,
  /** Still there, but no longer readable by the user. */
  NOT_READABLE
}
