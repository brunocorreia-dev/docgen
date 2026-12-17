package io.github.brunocorreiadev.docgen.backend.metrics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Privacy-safe usability event stored strictly in the local encrypted database. */
@Entity
@Table(name = "usage_event")
class UsageEvent {

  @Id private UUID id;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private UsageEventCategory category;

  @Enumerated(EnumType.STRING)
  @Column(name = "event_type", nullable = false, length = 40)
  private UsageEventType eventType;

  @Column(length = 60)
  private String code;

  @Column(length = 200)
  private String model;

  @Column(name = "numeric_value")
  private Long numericValue;

  @Column(name = "secondary_value")
  private Long secondaryValue;

  protected UsageEvent() {}

  UsageEvent(
      UUID id,
      Instant occurredAt,
      UsageEventCategory category,
      UsageEventType eventType,
      String code,
      String model,
      Long numericValue,
      Long secondaryValue) {
    this.id = id;
    this.occurredAt = occurredAt;
    this.category = category;
    this.eventType = eventType;
    this.code = code;
    this.model = model;
    this.numericValue = numericValue;
    this.secondaryValue = secondaryValue;
  }

  UUID id() {
    return id;
  }

  Instant occurredAt() {
    return occurredAt;
  }

  UsageEventCategory category() {
    return category;
  }

  UsageEventType eventType() {
    return eventType;
  }

  String code() {
    return code;
  }

  String model() {
    return model;
  }

  Long numericValue() {
    return numericValue;
  }

  Long secondaryValue() {
    return secondaryValue;
  }
}
