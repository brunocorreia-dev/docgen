package io.github.brunocorreiadev.docgen.backend.executions;

/** Where an operation is, from the proposal to its end. */
public enum OperationStatus {
  /** Prepared, and not asked yet: another operation of the step comes first. */
  PROPOSED,
  WAITING_APPROVAL,
  APPROVED,
  /** Being carried out; after a crash, possibly halfway. */
  RUNNING,
  DONE,
  REJECTED,
  /** Not asked or not answered, because the task stopped or a new proposal replaced it. */
  WITHDRAWN,
  /** Approved, but a file changed before it was written. Nothing was. */
  OUTDATED,
  FAILED;

  /** Whether nothing more will happen to it. */
  public boolean isFinal() {
    return switch (this) {
      case PROPOSED, WAITING_APPROVAL, APPROVED, RUNNING -> false;
      case DONE, REJECTED, WITHDRAWN, OUTDATED, FAILED -> true;
    };
  }
}
