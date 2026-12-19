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

/** One step of a task's state history. Written once, never updated. */
@Entity
@Table(name = "task_transition")
class TaskTransition {

  @Id private UUID id;

  @Column(name = "task_id", nullable = false)
  private UUID taskId;

  @Column(nullable = false)
  private int sequence;

  @Enumerated(EnumType.STRING)
  @Column(name = "from_state", length = 20)
  private TaskState from;

  @Enumerated(EnumType.STRING)
  @Column(name = "to_state", nullable = false, length = 20)
  private TaskState to;

  @Column(length = TaskService.MAX_COMMENT_LENGTH)
  private String reason;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private Actor actor;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  protected TaskTransition() {}

  TaskTransition(
      UUID taskId,
      int sequence,
      TaskState from,
      TaskState to,
      String reason,
      Actor actor,
      Instant occurredAt) {
    this.id = UUID.randomUUID();
    this.taskId = taskId;
    this.sequence = sequence;
    this.from = from;
    this.to = to;
    this.reason = reason;
    this.actor = actor;
    this.occurredAt = occurredAt;
  }

  int sequence() {
    return sequence;
  }

  TaskTransitionInfo toInfo() {
    return new TaskTransitionInfo(from, to, reason, actor, occurredAt);
  }
}
