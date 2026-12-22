package io.github.brunocorreiadev.docgen.backend.executions;

/** Where a step of an execution is. {@code SKIPPED} is a step the user's cancellation ended. */
public enum StepState {
  PENDING,
  RUNNING,
  SUCCEEDED,
  FAILED,
  SKIPPED
}
