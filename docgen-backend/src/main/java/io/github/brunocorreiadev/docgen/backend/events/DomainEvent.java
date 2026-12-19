package io.github.brunocorreiadev.docgen.backend.events;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A {@code domain_event} row. Package-private: only {@link EventRecord} leaves the package.
 *
 * <p>The id comes from {@code domain_event_seq} one value at a time ({@code allocationSize = 1}),
 * fetched when the row is persisted. {@link EventLog} persists only while it holds its commit lock,
 * so the ids follow the order of the commits.
 */
@Entity
@Table(name = "domain_event")
class DomainEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "domain_event_seq")
  @SequenceGenerator(
      name = "domain_event_seq",
      sequenceName = "domain_event_seq",
      allocationSize = 1)
  private Long id;

  @Column(nullable = false, length = EventType.MAX_NAME_LENGTH)
  private String type;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  @Column(name = "task_id")
  private UUID taskId;

  @Column(name = "execution_id")
  private UUID executionId;

  @Column(nullable = false, length = EventLog.MAX_PAYLOAD_LENGTH)
  private String payload;

  protected DomainEvent() {}

  DomainEvent(String type, Instant occurredAt, UUID taskId, UUID executionId, String payload) {
    this.type = type;
    this.occurredAt = occurredAt;
    this.taskId = taskId;
    this.executionId = executionId;
    this.payload = payload;
  }

  long id() {
    return id;
  }

  EventRecord toRecord() {
    return new EventRecord(id, type, occurredAt, taskId, executionId, payload);
  }
}
