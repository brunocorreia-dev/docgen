package io.github.brunocorreiadev.docgen.backend.reviews;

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
    Instant finishedAt) {

  public ReviewInfo {
    findings = List.copyOf(findings);
  }
}
