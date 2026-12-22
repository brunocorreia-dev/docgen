package io.github.brunocorreiadev.docgen.backend.executions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A row of {@code execution_step}: how far one step of the plan is. */
@Entity
@Table(name = "execution_step")
class ExecutionStep {

  @Id private UUID id;

  @Column(name = "execution_id", nullable = false, updatable = false)
  private UUID executionId;

  @Column(name = "step_index", nullable = false, updatable = false)
  private int index;

  @Column(nullable = false, updatable = false, length = 200)
  private String title;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private StepState state;

  @Column(nullable = false)
  private boolean answered;

  @Column(length = ExecutionWorkflow.MAX_SUMMARY_LENGTH)
  private String summary;

  @Column(name = "started_at")
  private Instant startedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  protected ExecutionStep() {}

  ExecutionStep(UUID executionId, int index, String title) {
    this.id = UUID.randomUUID();
    this.executionId = executionId;
    this.index = index;
    this.title = title;
    this.state = StepState.PENDING;
  }

  void start(Instant now) {
    state = StepState.RUNNING;
    if (startedAt == null) {
      startedAt = now;
    }
    finishedAt = null;
  }

  void finish(StepState end, Instant now) {
    state = end;
    finishedAt = now;
  }

  void answer(String summary) {
    this.summary = summary;
    this.answered = true;
  }

  /** The answer no longer stands: the Executor is asked again. */
  void askAgain() {
    answered = false;
  }

  int index() {
    return index;
  }

  String title() {
    return title;
  }

  StepState state() {
    return state;
  }

  boolean answered() {
    return answered;
  }

  StepInfo toInfo() {
    return new StepInfo(index, title, state, summary, startedAt, finishedAt);
  }
}
