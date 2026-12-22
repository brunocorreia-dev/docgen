package io.github.brunocorreiadev.docgen.backend.analysis;

import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import java.time.Instant;
import java.util.UUID;

/**
 * An analysis someone asked for, from the queue to its report.
 *
 * @param progress what the engine is doing, or null when it is not running or has not said yet
 * @param failureCode why there is no report; null unless {@code FAILED}
 * @param report null until {@code SUCCEEDED}, and in a list
 */
public record AnalysisInfo(
    UUID id,
    UUID projectId,
    OperationState state,
    String model,
    Instant createdAt,
    Instant startedAt,
    Instant finishedAt,
    Progress progress,
    String failureCode,
    String failureMessage,
    AnalysisReportInfo report) {

  /**
   * @param stage the engine's name for what it is doing, such as {@code generating}
   * @param percent how much of the stage is done, or null when the engine cannot tell
   */
  public record Progress(String stage, Double percent) {}
}
