package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A request for the user's approval, and the decision once taken. */
@Entity
@Table(name = "approval")
class Approval {

  @Id private UUID id;

  @Column(name = "task_id", nullable = false)
  private UUID taskId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private ApprovalKind kind;

  @Column(name = "subject_version", nullable = false)
  private int subjectVersion;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private ApprovalState state;

  @Column(length = TaskService.MAX_COMMENT_LENGTH)
  private String comment;

  @Column(name = "requested_at", nullable = false)
  private Instant requestedAt;

  @Column(name = "decided_at")
  private Instant decidedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "decided_by", length = 10)
  private Actor decidedBy;

  protected Approval() {}

  Approval(UUID taskId, ApprovalKind kind, int subjectVersion, Instant requestedAt) {
    this.id = UUID.randomUUID();
    this.taskId = taskId;
    this.kind = kind;
    this.subjectVersion = subjectVersion;
    this.state = ApprovalState.PENDING;
    this.requestedAt = requestedAt;
  }

  void decide(ApprovalState decision, Actor by, String comment, Instant now) {
    if (state != ApprovalState.PENDING || decision == ApprovalState.PENDING) {
      throw new IllegalStateException("Approval " + id + " is already " + state);
    }
    this.state = decision;
    this.decidedBy = by;
    this.comment = comment;
    this.decidedAt = now;
  }

  /** Whether this is what the user saw: same kind, same version. */
  boolean matches(ApprovalKind kind, int version) {
    return this.kind == kind && this.subjectVersion == version;
  }

  UUID taskId() {
    return taskId;
  }

  ApprovalKind kind() {
    return kind;
  }

  String comment() {
    return comment;
  }

  int subjectVersion() {
    return subjectVersion;
  }

  TaskInfo.PendingApproval toPending() {
    return new TaskInfo.PendingApproval(kind, subjectVersion, requestedAt);
  }
}
