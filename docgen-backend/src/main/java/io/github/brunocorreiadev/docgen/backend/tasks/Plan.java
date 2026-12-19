package io.github.brunocorreiadev.docgen.backend.tasks;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One version of a task's plan. Never updated: a new plan is a new version. */
@Entity
@Table(name = "plan")
class Plan {

  @Id private UUID id;

  @Column(name = "task_id", nullable = false)
  private UUID taskId;

  @Column(nullable = false)
  private int version;

  @Column(nullable = false, length = TaskWorkflow.MAX_TEXT_LENGTH)
  private String summary;

  /** JSON array of strings. */
  @Lob
  @Column(nullable = false)
  private String risks;

  /** JSON array of strings. */
  @Lob
  @Column(name = "acceptance_criteria", nullable = false)
  private String acceptanceCriteria;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected Plan() {}

  Plan(
      UUID taskId,
      int version,
      String summary,
      String risks,
      String acceptanceCriteria,
      Instant createdAt) {
    this.id = UUID.randomUUID();
    this.taskId = taskId;
    this.version = version;
    this.summary = summary;
    this.risks = risks;
    this.acceptanceCriteria = acceptanceCriteria;
    this.createdAt = createdAt;
  }

  UUID id() {
    return id;
  }

  UUID taskId() {
    return taskId;
  }

  int version() {
    return version;
  }

  String summary() {
    return summary;
  }

  String risks() {
    return risks;
  }

  String acceptanceCriteria() {
    return acceptanceCriteria;
  }

  Instant createdAt() {
    return createdAt;
  }
}
