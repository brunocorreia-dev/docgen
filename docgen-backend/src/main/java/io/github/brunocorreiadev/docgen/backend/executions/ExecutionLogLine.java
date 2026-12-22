package io.github.brunocorreiadev.docgen.backend.executions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A row of {@code execution_log}. Written once, never updated. */
@Entity
@Table(name = "execution_log")
class ExecutionLogLine {

  static final int MAX_MESSAGE_LENGTH = 2000;

  @Id private UUID id;

  @Column(name = "execution_id", nullable = false)
  private UUID executionId;

  @Column(nullable = false)
  private int sequence;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private LogLevel level;

  @Column(nullable = false, length = MAX_MESSAGE_LENGTH)
  private String message;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  protected ExecutionLogLine() {}

  ExecutionLogLine(
      UUID executionId, int sequence, LogLevel level, String message, Instant occurredAt) {
    this.id = UUID.randomUUID();
    this.executionId = executionId;
    this.sequence = sequence;
    this.level = level;
    this.message = message;
    this.occurredAt = occurredAt;
  }

  int sequence() {
    return sequence;
  }

  LogEntry toEntry() {
    return new LogEntry(sequence, level, message, occurredAt);
  }
}
