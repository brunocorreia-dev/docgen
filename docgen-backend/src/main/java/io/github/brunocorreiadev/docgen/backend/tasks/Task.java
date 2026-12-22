package io.github.brunocorreiadev.docgen.backend.tasks;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * A task row. Package-private: only {@link TaskInfo} leaves the Core. State changes go through
 * {@link #moveTo} and {@link #fail}, which refuse what {@link TaskState} does not allow; the
 * optimistic lock ({@code version}) makes a second concurrent change fail instead of overwriting.
 */
@Entity
@Table(name = "task")
class Task {

  @Id private UUID id;

  @Column(name = "project_id", nullable = false)
  private UUID projectId;

  @Column(nullable = false, length = TaskService.MAX_REQUEST_LENGTH)
  private String request;

  /** The model the agents use; null only for a task older than V9. */
  @Column(length = TaskService.MAX_MODEL_LENGTH, updatable = false)
  private String model;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private TaskState state;

  @Column(name = "completed_steps", nullable = false)
  private int completedSteps;

  @Column(name = "total_steps")
  private Integer totalSteps;

  @Column(name = "current_step", length = TaskWorkflow.MAX_STEP_TITLE_LENGTH)
  private String currentStep;

  @Column(name = "correction_count", nullable = false)
  private int correctionCount;

  @Column(name = "failure_code", length = 50)
  private String failureCode;

  @Column(name = "failure_message", length = TaskWorkflow.MAX_FAILURE_MESSAGE_LENGTH)
  private String failureMessage;

  @Column(name = "failure_recoverable")
  private Boolean failureRecoverable;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version private long version;

  protected Task() {}

  Task(UUID id, UUID projectId, String request, String model, Instant now) {
    this.id = id;
    this.projectId = projectId;
    this.request = request;
    this.model = model;
    this.state = TaskState.CREATED;
    this.createdAt = now;
    this.updatedAt = now;
  }

  /** Moves to {@code next}, or throws {@code INVALID_STATE} if the machine has no such edge. */
  void moveTo(TaskState next, Instant now) {
    if (!state.canMoveTo(next)) {
      throw TaskException.invalidState(id, state, "cannot move to " + next);
    }
    if (next == TaskState.FAILED) {
      throw new IllegalStateException("A failure needs a code: use fail()");
    }
    state = next;
    currentStep = null;
    updatedAt = now;
  }

  void fail(String code, String message, boolean recoverable, Instant now) {
    if (!state.canMoveTo(TaskState.FAILED)) {
      throw TaskException.invalidState(id, state, "cannot fail");
    }
    state = TaskState.FAILED;
    failureCode = code;
    failureMessage = message;
    failureRecoverable = recoverable;
    currentStep = null;
    updatedAt = now;
  }

  /**
   * Leaves a recoverable failure for {@code target}, the state of the last checkpoint (D-42). Not
   * an edge of {@link TaskState}: the caller has checked the checkpoint and the files.
   */
  void resumeTo(TaskState target, int completedSteps, Instant now) {
    if (state != TaskState.FAILED || !Boolean.TRUE.equals(failureRecoverable)) {
      throw new IllegalStateException("Only a recoverable failure resumes");
    }
    state = target;
    this.completedSteps = completedSteps;
    failureCode = null;
    failureMessage = null;
    failureRecoverable = null;
    currentStep = null;
    updatedAt = now;
  }

  void countCorrection() {
    correctionCount++;
  }

  /** The user asked for more corrections than the limit allows. */
  void forgetCorrections() {
    correctionCount = 0;
  }

  /** The execution goes on after the last step of the plan. */
  void stepAdded(Instant now) {
    totalSteps = totalSteps + 1;
    updatedAt = now;
  }

  void planned(int steps, Instant now) {
    totalSteps = steps;
    completedSteps = 0;
    correctionCount = 0; // The rounds are for getting one plan right.
    updatedAt = now;
  }

  void stepStarted(String title, Instant now) {
    currentStep = title;
    updatedAt = now;
  }

  void stepsCompleted(int completed, Instant now) {
    completedSteps = completed;
    currentStep = null;
    updatedAt = now;
  }

  UUID id() {
    return id;
  }

  UUID projectId() {
    return projectId;
  }

  String request() {
    return request;
  }

  String model() {
    return model;
  }

  TaskState state() {
    return state;
  }

  int completedSteps() {
    return completedSteps;
  }

  Integer totalSteps() {
    return totalSteps;
  }

  String currentStep() {
    return currentStep;
  }

  int correctionCount() {
    return correctionCount;
  }

  String failureCode() {
    return failureCode;
  }

  String failureMessage() {
    return failureMessage;
  }

  Boolean failureRecoverable() {
    return failureRecoverable;
  }

  Instant createdAt() {
    return createdAt;
  }

  Instant updatedAt() {
    return updatedAt;
  }
}
