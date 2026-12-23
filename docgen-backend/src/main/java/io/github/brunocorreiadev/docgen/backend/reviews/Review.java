package io.github.brunocorreiadev.docgen.backend.reviews;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A row of {@code review}. */
@Entity
@Table(name = "review")
class Review {

  @Id private UUID id;

  @Column(name = "task_id", nullable = false, updatable = false)
  private UUID taskId;

  @Column(name = "execution_id", nullable = false, updatable = false)
  private UUID executionId;

  @Column(nullable = false, updatable = false)
  private int number;

  @Column(nullable = false, updatable = false)
  private boolean requested;

  @Column(nullable = false, updatable = false, length = 200)
  private String model;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private ReviewState state;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private ReviewVerdict verdict;

  @Column(length = ReviewWorkflow.MAX_SUMMARY_LENGTH)
  private String summary;

  @Column(name = "failure_code", length = 50)
  private String failureCode;

  @Column(name = "failure_message", length = ReviewWorkflow.MAX_FAILURE_LENGTH)
  private String failureMessage;

  @Column(name = "started_at", nullable = false, updatable = false)
  private Instant startedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  @Column(name = "content_sha256", length = 64)
  private String contentSha256;

  protected Review() {}

  Review(UUID taskId, UUID executionId, int number, boolean requested, String model, Instant now) {
    this.id = UUID.randomUUID();
    this.taskId = taskId;
    this.executionId = executionId;
    this.number = number;
    this.requested = requested;
    this.model = model;
    this.state = ReviewState.RUNNING;
    this.startedAt = now;
  }

  void done(ReviewVerdict verdict, String summary, String contentSha256, Instant now) {
    this.contentSha256 = contentSha256;
    this.state = ReviewState.DONE;
    this.verdict = verdict;
    this.summary = summary;
    this.finishedAt = now;
  }

  void fail(String code, String message, Instant now) {
    this.state = ReviewState.FAILED;
    this.failureCode = code;
    this.failureMessage = message;
    this.finishedAt = now;
  }

  UUID id() {
    return id;
  }

  UUID taskId() {
    return taskId;
  }

  UUID executionId() {
    return executionId;
  }

  int number() {
    return number;
  }

  ReviewState state() {
    return state;
  }

  ReviewInfo toInfo(List<Finding> findings) {
    return new ReviewInfo(
        id,
        taskId,
        executionId,
        number,
        requested,
        model,
        state,
        verdict,
        summary,
        findings,
        failureCode,
        failureMessage,
        startedAt,
        finishedAt,
        contentSha256);
  }
}
