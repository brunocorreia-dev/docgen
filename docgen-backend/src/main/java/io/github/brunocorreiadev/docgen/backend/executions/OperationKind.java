package io.github.brunocorreiadev.docgen.backend.executions;

/** What an operation does outside the database. */
public enum OperationKind {
  /** Creates and modifies files. */
  CHANGE_SET,
  /** Deletes files: always a question of its own (D-36). */
  DELETION,
  /** Runs one of the commands the user declared for the project (D-35). */
  COMMAND
}
