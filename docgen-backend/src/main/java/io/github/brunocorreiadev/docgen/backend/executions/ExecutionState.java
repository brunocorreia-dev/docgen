package io.github.brunocorreiadev.docgen.backend.executions;

/** Where a run of a plan is. While it waits for the user it is still {@code RUNNING}. */
public enum ExecutionState {
  RUNNING,
  SUCCEEDED,
  FAILED,
  CANCELLED
}
