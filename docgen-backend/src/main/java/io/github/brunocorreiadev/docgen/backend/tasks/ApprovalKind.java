package io.github.brunocorreiadev.docgen.backend.tasks;

/** What a task in {@link TaskState#WAITING_APPROVAL} waits for. */
public enum ApprovalKind {
  /** A version of the plan, before any change is made. */
  PLAN,
  /** An operation proposed during execution: a change set or a command (B7). */
  OPERATION
}
