package io.github.brunocorreiadev.docgen.backend.requirements;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "requirement_review")
class RequirementReview {

  @Id private UUID id;

  @Column(name = "project_id", nullable = false)
  private UUID projectId;

  @Column(name = "operation_id", nullable = false)
  private UUID operationId;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(nullable = false, length = 200)
  private String model;

  @Column(name = "prompt_version", nullable = false, length = 100)
  private String promptVersion;

  @Lob
  @Column(nullable = false)
  private String result;

  protected RequirementReview() {}

  RequirementReview(
      UUID projectId,
      UUID operationId,
      Instant createdAt,
      String model,
      String promptVersion,
      String result) {
    this.id = UUID.randomUUID();
    this.projectId = projectId;
    this.operationId = operationId;
    this.createdAt = createdAt;
    this.model = model;
    this.promptVersion = promptVersion;
    this.result = result;
  }

  UUID id() {
    return id;
  }

  UUID projectId() {
    return projectId;
  }

  UUID operationId() {
    return operationId;
  }

  Instant createdAt() {
    return createdAt;
  }

  String model() {
    return model;
  }

  String promptVersion() {
    return promptVersion;
  }

  String result() {
    return result;
  }
}
