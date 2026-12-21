package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.memory.SyncReport;

/** The {@code SyncReport} schema: what one scan of the vault found. */
public record SyncReportView(
    int files,
    int added,
    int updated,
    int removed,
    int skipped,
    boolean truncated,
    String syncedAt) {

  public static SyncReportView of(SyncReport report) {
    return new SyncReportView(
        report.files(),
        report.added(),
        report.updated(),
        report.removed(),
        report.skipped(),
        report.truncated(),
        report.syncedAt().toString());
  }
}
