package io.github.brunocorreiadev.docgen.backend.executions;

/** What the user is asked to approve in an execution. */
public enum OperationKind {
  /** Creates and modifies files. */
  CHANGE_SET,
  /** Deletes files: always a question of its own (D-36). */
  DELETION,
  /** Runs one of the commands the user declared for the project (D-35). */
  COMMAND,
  /** Adds a step to the execution, to correct what a verification or the review found (D-49). */
  CORRECTION
}
