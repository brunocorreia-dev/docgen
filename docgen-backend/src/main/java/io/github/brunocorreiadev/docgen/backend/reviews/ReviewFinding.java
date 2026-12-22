package io.github.brunocorreiadev.docgen.backend.reviews;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** A row of {@code review_finding}. */
@Entity
@Table(name = "review_finding")
class ReviewFinding {

  @Id private UUID id;

  @Column(name = "review_id", nullable = false, updatable = false)
  private UUID reviewId;

  @Column(nullable = false, updatable = false)
  private int position;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false, length = 20)
  private FindingSource source;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false, length = 20)
  private FindingCategory category;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false, length = 20)
  private FindingSeverity severity;

  @Column(updatable = false, length = Finding.MAX_PATH_LENGTH)
  private String path;

  @Column(nullable = false, updatable = false, length = Finding.MAX_TEXT_LENGTH)
  private String message;

  @Column(updatable = false, length = Finding.MAX_TEXT_LENGTH)
  private String suggestion;

  protected ReviewFinding() {}

  ReviewFinding(UUID reviewId, int position, Finding finding) {
    this.id = UUID.randomUUID();
    this.reviewId = reviewId;
    this.position = position;
    this.source = finding.source();
    this.category = finding.category();
    this.severity = finding.severity();
    this.path = finding.path();
    this.message = finding.message();
    this.suggestion = finding.suggestion();
  }

  UUID reviewId() {
    return reviewId;
  }

  Finding toFinding() {
    return new Finding(source, category, severity, path, message, suggestion);
  }
}
