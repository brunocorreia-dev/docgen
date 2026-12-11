package io.github.brunocorreiadev.docgen.backend.documents;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "document")
class Document {

  @Id private UUID id;

  @Column(name = "project_id", nullable = false)
  private UUID projectId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private DocumentKind kind;

  @Column(name = "target_path", nullable = false, length = 1000)
  private String targetPath;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version private long version;

  protected Document() {}

  Document(UUID id, UUID projectId, DocumentKind kind, String targetPath, Instant now) {
    this.id = id;
    this.projectId = projectId;
    this.kind = kind;
    this.targetPath = targetPath;
    this.createdAt = now;
    this.updatedAt = now;
  }

  UUID id() {
    return id;
  }

  UUID projectId() {
    return projectId;
  }

  DocumentKind kind() {
    return kind;
  }

  String targetPath() {
    return targetPath;
  }

  void touch(Instant now) {
    updatedAt = now;
  }

  DocumentInfo toInfo(int latestVersion) {
    return new DocumentInfo(id, projectId, kind, targetPath, createdAt, updatedAt, latestVersion);
  }
}
