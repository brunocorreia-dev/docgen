package io.github.brunocorreiadev.docgen.backend.tasks;

/** Where an approval request stands. Only one request of a task is {@code PENDING} at a time. */
public enum ApprovalState {
  PENDING,
  APPROVED,
  REJECTED,
  /** The task was cancelled or failed before anyone decided. */
  WITHDRAWN
}
