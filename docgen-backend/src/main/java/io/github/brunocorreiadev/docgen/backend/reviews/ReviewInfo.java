package io.github.brunocorreiadev.docgen.backend.reviews;

import io.github.brunocorreiadev.docgen.backend.files.ContentSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A review of what an execution changed.
 *
 * @param number order within the task, from 1
 * @param requested whether the user asked for it, instead of being part of the execution
 * @param verdict null unless {@code DONE}
 * @param summary written by the model; null unless {@code DONE}
 * @param findings the ones to be solved first
 * @param failureCode why there is no review; null unless {@code FAILED}
 * @param contentSha256 the content of the project it looked at ({@link ContentSnapshot#sha256()});
 *     null when not known, and then it cannot be said to be about the files as they are
 */
public record ReviewInfo(
    UUID id,
    UUID taskId,
    UUID executionId,
    int number,
    boolean requested,
    String model,
    ReviewState state,
    ReviewVerdict verdict,
    String summary,
    List<Finding> findings,
    String failureCode,
    String failureMessage,
    Instant startedAt,
    Instant finishedAt,
    String contentSha256) {

  public ReviewInfo {
    findings = List.copyOf(findings);
  }
}
