package io.github.brunocorreiadev.docgen.backend.executions;

/**
 * What the Orchestrator does next in a step.
 *
 * @param operation the number of the operation, for {@code CARRY_OUT} and {@code ASK}; 0 otherwise
 */
public record NextMove(Kind kind, int operation) {

  public enum Kind {
    /** The user approved an operation: do it, or finish it after an interruption. */
    CARRY_OUT,
    /** An operation waits its turn: ask the user about it. */
    ASK,
    /** Ask the Executor for the step's changes. */
    WORK,
    /** Everything the step needed was decided and done. */
    FINISH
  }
}
