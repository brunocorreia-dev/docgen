package io.github.brunocorreiadev.docgen.backend.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One row of the audit trail. Written once, never updated. */
@Entity
@Table(name = "audit_event")
class AuditEvent {

  @Id private UUID id;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private Actor actor;

  @Column(nullable = false, length = 50)
  private String action;

  @Column(name = "project_id")
  private UUID projectId;

  @Column(name = "task_id")
  private UUID taskId;

  @Lob private String detail;

  protected AuditEvent() {}

  AuditEvent(
      UUID id,
      Instant occurredAt,
      Actor actor,
      String action,
      UUID projectId,
      UUID taskId,
      String detail) {
    this.id = id;
    this.occurredAt = occurredAt;
    this.actor = actor;
    this.action = action;
    this.projectId = projectId;
    this.taskId = taskId;
    this.detail = detail;
  }

  AuditEventInfo toInfo() {
    return new AuditEventInfo(
        id, occurredAt, actor, action, projectId, taskId, AuditService.parse(detail));
  }
}
