package io.github.brunocorreiadev.docgen.backend.executions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A row of {@code execution}: one run of an approved plan. */
@Entity
@Table(name = "execution")
class Execution {

  @Id private UUID id;

  @Column(name = "task_id", nullable = false, updatable = false)
  private UUID taskId;

  @Column(nullable = false, updatable = false)
  private int number;

  @Column(name = "plan_version", nullable = false, updatable = false)
  private int planVersion;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private ExecutionState state;

  @Column(name = "verification_from")
  private Integer verificationFrom;

  @Column(name = "started_at", nullable = false, updatable = false)
  private Instant startedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  protected Execution() {}

  Execution(UUID taskId, int number, int planVersion, Instant now) {
    this.id = UUID.randomUUID();
    this.taskId = taskId;
    this.number = number;
    this.planVersion = planVersion;
    this.state = ExecutionState.RUNNING;
    this.startedAt = now;
  }

  void finish(ExecutionState end, Instant now) {
    state = end;
    finishedAt = now;
  }

  /** A failed execution goes on when its task is resumed, and is verified from the start. */
  void reopen() {
    state = ExecutionState.RUNNING;
    finishedAt = null;
    verificationFrom = null;
  }

  /** Starts a round of verifications whose operations are numbered from {@code number}. */
  void verifyFrom(int number) {
    verificationFrom = number;
  }

  /** The files are about to change again: what was verified no longer says anything. */
  void forgetVerifications() {
    verificationFrom = null;
  }

  Integer verificationFrom() {
    return verificationFrom;
  }

  UUID id() {
    return id;
  }

  UUID taskId() {
    return taskId;
  }

  int number() {
    return number;
  }

  int planVersion() {
    return planVersion;
  }

  ExecutionState state() {
    return state;
  }

  Instant startedAt() {
    return startedAt;
  }

  Instant finishedAt() {
    return finishedAt;
  }
}
