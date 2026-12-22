package io.github.brunocorreiadev.docgen.backend.executions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A row of {@code execution_operation}: something to do outside the database, and its fate. */
@Entity
@Table(name = "execution_operation")
class ExecutionOperation {

  @Id private UUID id;

  @Column(name = "execution_id", nullable = false, updatable = false)
  private UUID executionId;

  @Column(name = "task_id", nullable = false, updatable = false)
  private UUID taskId;

  @Column(nullable = false, updatable = false)
  private int number;

  @Column(name = "step_index", updatable = false)
  private Integer stepIndex;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false, length = 20)
  private OperationKind kind;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private OperationStatus state;

  @Column(nullable = false, updatable = false, length = ExecutionWorkflow.MAX_SUMMARY_LENGTH)
  private String summary;

  @Lob
  @Column(nullable = false, updatable = false)
  private String warnings;

  @Column(length = ExecutionWorkflow.MAX_SUMMARY_LENGTH)
  private String comment;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "decided_at")
  private Instant decidedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  protected ExecutionOperation() {}

  ExecutionOperation(
      Execution execution,
      int number,
      Integer stepIndex,
      OperationKind kind,
      String summary,
      String warnings,
      Instant now) {
    this.id = UUID.randomUUID();
    this.executionId = execution.id();
    this.taskId = execution.taskId();
    this.number = number;
    this.stepIndex = stepIndex;
    this.kind = kind;
    this.state = OperationStatus.PROPOSED;
    this.summary = summary;
    this.warnings = warnings;
    this.createdAt = now;
  }

  void ask() {
    require(OperationStatus.PROPOSED);
    state = OperationStatus.WAITING_APPROVAL;
  }

  void decide(OperationStatus decision, String comment, Instant now) {
    require(OperationStatus.WAITING_APPROVAL);
    state = decision;
    this.comment = comment;
    decidedAt = now;
    if (decision.isFinal()) {
      finishedAt = now;
    }
  }

  /** Approved in advance by the user, when they declared the command. */
  void preapprove(Instant now) {
    require(OperationStatus.PROPOSED);
    state = OperationStatus.APPROVED;
    decidedAt = now;
  }

  void run() {
    if (state != OperationStatus.RUNNING) {
      require(OperationStatus.APPROVED);
    }
    state = OperationStatus.RUNNING;
    comment = null; // What an earlier attempt left behind is up to this one.
  }

  /** Says what an attempt left behind, while the operation waits for another one. */
  void explain(String comment) {
    require(OperationStatus.RUNNING);
    this.comment = comment;
  }

  void finish(OperationStatus end, String comment, Instant now) {
    if (state.isFinal()) {
      throw new IllegalStateException("Operation " + number + " is already " + state);
    }
    state = end;
    this.comment = comment;
    finishedAt = now;
  }

  private void require(OperationStatus expected) {
    if (state != expected) {
      throw new IllegalStateException("Operation " + number + " is " + state + ", not " + expected);
    }
  }

  UUID id() {
    return id;
  }

  UUID executionId() {
    return executionId;
  }

  UUID taskId() {
    return taskId;
  }

  int number() {
    return number;
  }

  Integer stepIndex() {
    return stepIndex;
  }

  OperationKind kind() {
    return kind;
  }

  OperationStatus state() {
    return state;
  }

  String summary() {
    return summary;
  }

  String warnings() {
    return warnings;
  }

  String comment() {
    return comment;
  }

  Instant createdAt() {
    return createdAt;
  }

  Instant decidedAt() {
    return decidedAt;
  }

  Instant finishedAt() {
    return finishedAt;
  }
}
