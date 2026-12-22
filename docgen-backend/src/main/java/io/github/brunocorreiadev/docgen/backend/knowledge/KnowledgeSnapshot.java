package io.github.brunocorreiadev.docgen.backend.knowledge;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** The stored map of a project; see {@code V8__knowledge_snapshot.sql}. */
@Entity
@Table(name = "knowledge_snapshot")
class KnowledgeSnapshot {

  @Id
  @Column(name = "project_id")
  private UUID projectId;

  @Column(nullable = false)
  private int format;

  @Column(nullable = false, length = 64)
  private String fingerprint;

  @Column(name = "generated_at", nullable = false)
  private Instant generatedAt;

  @Lob
  @Column(nullable = false)
  private String content;

  protected KnowledgeSnapshot() {}

  KnowledgeSnapshot(
      UUID projectId, int format, String fingerprint, Instant generatedAt, String content) {
    this.projectId = projectId;
    this.format = format;
    this.fingerprint = fingerprint;
    this.generatedAt = generatedAt;
    this.content = content;
  }

  UUID projectId() {
    return projectId;
  }

  int format() {
    return format;
  }

  String fingerprint() {
    return fingerprint;
  }

  Instant generatedAt() {
    return generatedAt;
  }

  String content() {
    return content;
  }
}
