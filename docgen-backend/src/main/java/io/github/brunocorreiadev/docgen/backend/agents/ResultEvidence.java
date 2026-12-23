package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.files.ContentSnapshot;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import org.springframework.stereotype.Component;

/**
 * Compares what was verified and reviewed with the files on disk. The one place that decides
 * whether an earlier result may be told as being about them, for the review, the history of the
 * task and its report alike (D-49).
 */
@Component
class ResultEvidence {

  private final FileGuardian guardian;
  private final ChangedFiles changed;
  private final ReviewService reviews;

  ResultEvidence(FileGuardian guardian, ChangedFiles changed, ReviewService reviews) {
    this.guardian = guardian;
    this.changed = changed;
    this.reviews = reviews;
  }

  /**
   * What is known of the files at one moment. Taken again whenever the user may have had the time
   * to edit one.
   *
   * @param content null when it cannot be told
   * @param review the last review of the execution, or null
   */
  record Known(String content, Verifications verifications, ReviewInfo review) {

    /** Whether the last review came to a verdict about these very files. */
    boolean reviewed() {
      return hasVerdict() && content != null && content.equals(review.contentSha256());
    }

    /** Whether there is a verdict, but on files that may be others. */
    boolean reviewOutdated() {
      return hasVerdict() && !reviewed();
    }

    private boolean hasVerdict() {
      return review != null && review.verdict() != null;
    }
  }

  Known about(ProjectInfo project, ExecutionInfo execution) {
    String content = content(project);
    return new Known(
        content,
        Verifications.of(changed.ofExecution(execution), content),
        reviews
            .latest(execution.taskId())
            .filter(last -> last.executionId().equals(execution.id()))
            .orElse(null));
  }

  /** The content of the project now; null when it cannot be told. */
  String content(ProjectInfo project) {
    return guardian.snapshot(project).map(ContentSnapshot::sha256).orElse(null);
  }
}
