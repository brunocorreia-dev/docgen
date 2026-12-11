package io.github.brunocorreiadev.docgen.backend.chat;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "conversation")
class Conversation {

  @Id private UUID id;

  @Column(name = "project_id", nullable = false)
  private UUID projectId;

  @Column(nullable = false, length = 200)
  private String title;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version private long version;

  protected Conversation() {}

  Conversation(UUID id, UUID projectId, String title, Instant now) {
    this.id = id;
    this.projectId = projectId;
    this.title = title;
    this.createdAt = now;
    this.updatedAt = now;
  }

  UUID id() {
    return id;
  }

  UUID projectId() {
    return projectId;
  }

  void rename(String newTitle, Instant now) {
    title = newTitle;
    updatedAt = now;
  }

  void touch(Instant now) {
    updatedAt = now;
  }

  ConversationInfo toInfo() {
    return new ConversationInfo(id, projectId, title, createdAt, updatedAt);
  }
}
