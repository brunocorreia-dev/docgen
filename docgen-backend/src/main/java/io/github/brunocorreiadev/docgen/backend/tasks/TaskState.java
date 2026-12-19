package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Life cycle of an engineering task (target architecture §5.2). The Core owns it: agents ask for a
 * transition, this enum decides whether it exists.
 *
 * <pre>
 * CREATED          → ANALYZING
 * ANALYZING        → PLANNING
 * PLANNING         → WAITING_APPROVAL   (a plan was submitted)
 * WAITING_APPROVAL → APPROVED           (plan approved)
 *                  → PLANNING           (plan rejected, with a comment)
 *                  → EXECUTING          (operation approved or rejected)
 * APPROVED         → EXECUTING
 * EXECUTING        → WAITING_APPROVAL   (an operation needs approval)
 *                  → VALIDATING
 * VALIDATING       → REVIEWING
 *                  → EXECUTING          (correction: a test failed)
 * REVIEWING        → COMPLETED
 *                  → EXECUTING          (correction: changes requested)
 * </pre>
 *
 * <p>Every state that is not final may also go to {@link #CANCELLED} or {@link #FAILED}. {@code
 * COMPLETED} and {@code CANCELLED} are final. {@code FAILED} is final for this machine: only an
 * explicit resume of a recoverable failure leaves it (D-42), and that is not a transition of this
 * table but a return to a checkpoint ({@code TaskService.resume}).
 */
public enum TaskState {
  CREATED,
  ANALYZING,
  PLANNING,
  WAITING_APPROVAL,
  APPROVED,
  EXECUTING,
  VALIDATING,
  REVIEWING,
  COMPLETED,
  FAILED,
  CANCELLED;

  private static final Set<TaskState> WORKING =
      Collections.unmodifiableSet(
          EnumSet.of(ANALYZING, PLANNING, EXECUTING, VALIDATING, REVIEWING));

  /** Whether a task in this state can move to {@code next}. */
  public boolean canMoveTo(TaskState next) {
    return successors().contains(next);
  }

  /** The states no transition leaves: {@code COMPLETED}, {@code FAILED} and {@code CANCELLED}. */
  public static Set<TaskState> finalStates() {
    EnumSet<TaskState> over = EnumSet.noneOf(TaskState.class);
    for (TaskState state : values()) {
      if (state.isFinal()) {
        over.add(state);
      }
    }
    return over;
  }

  /** Whether the task is over: no transition leaves this state. */
  public boolean isFinal() {
    return successors().isEmpty();
  }

  /**
   * Whether an agent is working in this state. A task found in one of these states when the
   * application starts was interrupted: nothing works on it any more (D-42). Checkpoints are taken
   * only in these states, and a resume returns to one of them.
   */
  public boolean isWorking() {
    return WORKING.contains(this);
  }

  /** The states {@link #isWorking()} accepts. */
  public static Set<TaskState> workingStates() {
    return WORKING;
  }

  /** States that come after this one in the table (cancellation and failure included). */
  public Set<TaskState> successors() {
    Set<TaskState> next =
        switch (this) {
          case CREATED -> EnumSet.of(ANALYZING);
          case ANALYZING -> EnumSet.of(PLANNING);
          case PLANNING -> EnumSet.of(WAITING_APPROVAL);
          // Approved plan → APPROVED; rejected plan → PLANNING, with the comment as input; an
          // operation, approved or rejected, → back to EXECUTING, which carries on with the answer.
          case WAITING_APPROVAL -> EnumSet.of(APPROVED, PLANNING, EXECUTING);
          case APPROVED -> EnumSet.of(EXECUTING);
          case EXECUTING -> EnumSet.of(WAITING_APPROVAL, VALIDATING);
          // Back to EXECUTING is a correction: a failed test or changes asked by the review.
          case VALIDATING -> EnumSet.of(REVIEWING, EXECUTING);
          case REVIEWING -> EnumSet.of(EXECUTING, COMPLETED);
          case COMPLETED, FAILED, CANCELLED -> EnumSet.noneOf(TaskState.class);
        };
    if (!next.isEmpty()) {
      next.add(CANCELLED);
      next.add(FAILED);
    }
    return Collections.unmodifiableSet(next);
  }

  /** Whether moving from this state to {@code next} is a correction iteration (§5.2). */
  boolean isCorrection(TaskState next) {
    return next == EXECUTING && (this == VALIDATING || this == REVIEWING);
  }
}
