package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisInfo;

/** The {@code Analysis} schema: an analysis someone asked for, from the queue to its report. */
public record AnalysisView(
    String id,
    String projectId,
    String state,
    String model,
    String createdAt,
    String startedAt,
    String finishedAt,
    ProgressView progress,
    FailureView failure,
    AnalysisReportView report) {

  /** The {@code AnalysisProgress} schema. */
  public record ProgressView(String stage, Double percent) {}

  /** The {@code AnalysisFailure} schema. */
  public record FailureView(String code, String message) {}

  public static AnalysisView of(AnalysisInfo analysis) {
    return new AnalysisView(
        analysis.id().toString(),
        analysis.projectId().toString(),
        analysis.state().name(),
        analysis.model(),
        ExecutionView.text(analysis.createdAt()),
        ExecutionView.text(analysis.startedAt()),
        ExecutionView.text(analysis.finishedAt()),
        analysis.progress() == null
            ? null
            : new ProgressView(analysis.progress().stage(), analysis.progress().percent()),
        analysis.failureCode() == null
            ? null
            : new FailureView(analysis.failureCode(), analysis.failureMessage()),
        analysis.report() == null ? null : AnalysisReportView.of(analysis.report()));
  }
}
