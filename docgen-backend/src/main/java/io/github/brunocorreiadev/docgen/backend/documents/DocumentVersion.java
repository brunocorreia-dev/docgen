package io.github.brunocorreiadev.docgen.backend.documents;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "document_version")
class DocumentVersion {

  @Id private UUID id;

  @Column(name = "document_id", nullable = false)
  private UUID documentId;

  @Column(nullable = false)
  private int number;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private VersionSource source;

  @Lob
  @Column(nullable = false)
  private String content;

  @Column(nullable = false, length = 64)
  private String sha256;

  @Column(name = "operation_id")
  private UUID operationId;

  @Column(length = 200)
  private String model;

  @Column(name = "prompt_version", length = 100)
  private String promptVersion;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "applied_at")
  private Instant appliedAt;

  protected DocumentVersion() {}

  DocumentVersion(
      UUID id,
      UUID documentId,
      int number,
      VersionSource source,
      String content,
      String sha256,
      UUID operationId,
      String model,
      String promptVersion,
      Instant createdAt) {
    this.id = id;
    this.documentId = documentId;
    this.number = number;
    this.source = source;
    this.content = content;
    this.sha256 = sha256;
    this.operationId = operationId;
    this.model = model;
    this.promptVersion = promptVersion;
    this.createdAt = createdAt;
  }

  UUID id() {
    return id;
  }

  UUID documentId() {
    return documentId;
  }

  int number() {
    return number;
  }

  String content() {
    return content;
  }

  String sha256() {
    return sha256;
  }

  String model() {
    return model;
  }

  void markApplied(Instant now) {
    appliedAt = now;
  }

  DocumentVersionInfo toInfo() {
    return new DocumentVersionInfo(
        id,
        documentId,
        number,
        source,
        sha256,
        content.length(),
        operationId,
        model,
        promptVersion,
        createdAt,
        appliedAt);
  }
}
