package io.github.brunocorreiadev.docgen.backend.tasks;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** What a finished step left behind (D-42). Written once, never updated. */
@Entity
@Table(name = "task_checkpoint")
class TaskCheckpoint {

  @Id private UUID id;

  @Column(name = "task_id", nullable = false)
  private UUID taskId;

  @Column(nullable = false)
  private int sequence;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private TaskState state;

  @Column(name = "step_key", nullable = false, length = TaskWorkflow.MAX_STEP_KEY_LENGTH)
  private String stepKey;

  @Column(name = "completed_steps", nullable = false)
  private int completedSteps;

  @Lob
  @Column(nullable = false)
  private String result;

  @Lob
  @Column(name = "touched_files", nullable = false)
  private String touchedFiles;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected TaskCheckpoint() {}

  TaskCheckpoint(
      UUID taskId,
      int sequence,
      TaskState state,
      String stepKey,
      int completedSteps,
      String result,
      String touchedFiles,
      Instant createdAt) {
    this.id = UUID.randomUUID();
    this.taskId = taskId;
    this.sequence = sequence;
    this.state = state;
    this.stepKey = stepKey;
    this.completedSteps = completedSteps;
    this.result = result;
    this.touchedFiles = touchedFiles;
    this.createdAt = createdAt;
  }

  int sequence() {
    return sequence;
  }

  TaskState state() {
    return state;
  }

  String stepKey() {
    return stepKey;
  }

  int completedSteps() {
    return completedSteps;
  }

  String result() {
    return result;
  }

  String touchedFiles() {
    return touchedFiles;
  }
}
