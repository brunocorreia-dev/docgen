package io.github.brunocorreiadev.docgen.backend.commands;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A row of {@code project_command_policy}: the switch of a project. */
@Entity
@Table(name = "project_command_policy")
class ProjectCommandPolicy {

  @Id
  @Column(name = "project_id")
  private UUID projectId;

  @Column(nullable = false)
  private boolean enabled;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected ProjectCommandPolicy() {}

  ProjectCommandPolicy(UUID projectId, boolean enabled, Instant now) {
    this.projectId = projectId;
    set(enabled, now);
  }

  final void set(boolean enabled, Instant now) {
    this.enabled = enabled;
    this.updatedAt = now;
  }

  boolean enabled() {
    return enabled;
  }
}
