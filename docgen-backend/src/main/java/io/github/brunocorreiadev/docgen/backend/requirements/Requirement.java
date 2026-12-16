package io.github.brunocorreiadev.docgen.backend.requirements;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "requirement")
class Requirement {

  @Id private UUID id;

  @Column(name = "project_id", nullable = false)
  private UUID projectId;

  @Column(nullable = false, length = 20)
  private String code;

  @Column(nullable = false)
  private int number;

  @Column(nullable = false, length = 200)
  private String title;

  @Lob
  @Column(nullable = false)
  private String description;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private RequirementCategory category;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private RequirementPriority priority;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private RequirementStatus status;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version private long version;

  protected Requirement() {}

  Requirement(UUID projectId, int number, RequirementInput input, Instant now) {
    this.id = UUID.randomUUID();
    this.projectId = projectId;
    this.number = number;
    this.code = code(number);
    this.status = RequirementStatus.DRAFT;
    this.createdAt = now;
    apply(input, now);
  }

  static String code(int number) {
    return String.format(java.util.Locale.ROOT, "REQ-%03d", number);
  }

  void apply(RequirementInput input, Instant now) {
    this.title = input.title();
    this.description = input.description();
    this.category = input.category();
    this.priority = input.priority();
    this.updatedAt = now;
  }

  void status(RequirementStatus status, Instant now) {
    this.status = status;
    this.updatedAt = now;
  }

  UUID id() {
    return id;
  }

  UUID projectId() {
    return projectId;
  }

  RequirementInfo toInfo() {
    return new RequirementInfo(
        id, projectId, code, title, description, category, priority, status, createdAt, updatedAt);
  }
}
