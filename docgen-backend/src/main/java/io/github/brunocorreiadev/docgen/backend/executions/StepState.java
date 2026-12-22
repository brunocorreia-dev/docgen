package io.github.brunocorreiadev.docgen.backend.executions;

/**
 * Where a step of an execution is. {@code SKIPPED} is a step the user's cancellation ended, or one
 * that only helps and could not be done.
 */
public enum StepState {
  PENDING,
  RUNNING,
  SUCCEEDED,
  FAILED,
  SKIPPED
}
