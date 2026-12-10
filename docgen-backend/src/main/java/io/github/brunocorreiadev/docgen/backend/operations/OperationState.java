package io.github.brunocorreiadev.docgen.backend.operations;

import java.util.EnumSet;
import java.util.Set;

/**
 * Life cycle of an operation (EP02-T07). Java owns it: the engine never changes a state, the
 * backend records what happened.
 *
 * <pre>
 * PENDING ──► RUNNING ──► SUCCEEDED
 *    │           ├──────► FAILED
 *    │           └──────► CANCELLED
 *    ├──────────────────► FAILED
 *    └──────────────────► CANCELLED
 * </pre>
 */
public enum OperationState {
  PENDING,
  RUNNING,
  SUCCEEDED,
  FAILED,
  CANCELLED;

  /** Whether an operation in this state can move to {@code next}. */
  public boolean canMoveTo(OperationState next) {
    return successors().contains(next);
  }

  /** Whether the operation is over (no state follows). */
  public boolean isFinal() {
    return successors().isEmpty();
  }

  private Set<OperationState> successors() {
    return switch (this) {
      case PENDING -> EnumSet.of(RUNNING, FAILED, CANCELLED);
      case RUNNING -> EnumSet.of(SUCCEEDED, FAILED, CANCELLED);
      case SUCCEEDED, FAILED, CANCELLED -> EnumSet.noneOf(OperationState.class);
    };
  }
}
