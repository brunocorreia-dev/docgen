package io.github.brunocorreiadev.docgen.backend.commands;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** A row of {@code project_command}. */
@Entity
@Table(name = "project_command")
class ProjectCommand {

  static final int MAX_NAME_LENGTH = 40;

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

  @Id private UUID id;

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(nullable = false, updatable = false, length = MAX_NAME_LENGTH)
  private String name;

  @Lob
  @Column(name = "command_line", nullable = false)
  private String line;

  @Column(name = "timeout_seconds", nullable = false)
  private int timeoutSeconds;

  @Column(nullable = false)
  private boolean verification;

  @Column(nullable = false)
  private boolean preapproved;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected ProjectCommand() {}

  ProjectCommand(UUID projectId, CommandDraft draft, Instant now) {
    this.id = UUID.randomUUID();
    this.projectId = projectId;
    this.name = draft.name();
    this.createdAt = now;
    update(draft, now);
  }

  final void update(CommandDraft draft, Instant now) {
    line = JSON.writeValueAsString(draft.line());
    timeoutSeconds = draft.timeoutSeconds();
    verification = draft.verification();
    preapproved = draft.preapproved();
    updatedAt = now;
  }

  CommandInfo toInfo() {
    return new CommandInfo(
        name,
        JSON.readValue(line, STRINGS),
        Duration.ofSeconds(timeoutSeconds),
        verification,
        preapproved,
        updatedAt);
  }
}
