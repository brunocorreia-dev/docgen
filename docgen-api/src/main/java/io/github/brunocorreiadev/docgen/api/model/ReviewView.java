package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import java.util.List;

/**
 * The {@code Review} schema: what the Reviewer, and DocGen itself, found in what a task changed.
 */
public record ReviewView(
    String id,
    String taskId,
    String executionId,
    int number,
    boolean requested,
    String model,
    String state,
    String verdict,
    String summary,
    List<FindingView> findings,
    FailureView failure,
    String startedAt,
    String finishedAt) {

  /** The {@code ReviewFinding} schema. */
  public record FindingView(
      String source,
      String category,
      String severity,
      String path,
      String message,
      String suggestion) {

    static FindingView of(Finding finding) {
      return new FindingView(
          finding.source().name(),
          finding.category().name(),
          finding.severity().name(),
          finding.path(),
          finding.message(),
          finding.suggestion());
    }
  }

  /** The {@code ReviewFailure} schema. */
  public record FailureView(String code, String message) {}

  public static ReviewView of(ReviewInfo review) {
    return new ReviewView(
        review.id().toString(),
        review.taskId().toString(),
        review.executionId().toString(),
        review.number(),
        review.requested(),
        review.model(),
        review.state().name(),
        review.verdict() == null ? null : review.verdict().name(),
        review.summary(),
        review.findings().stream().map(FindingView::of).toList(),
        review.failureCode() == null
            ? null
            : new FailureView(review.failureCode(), review.failureMessage()),
        ExecutionView.text(review.startedAt()),
        ExecutionView.text(review.finishedAt()));
  }
}
