package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInspection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The {@code ProjectInspection} schema. */
public record InspectionView(
    String projectId,
    String repositoryStatus,
    int includedFiles,
    long includedBytes,
    boolean truncated,
    Excluded excluded,
    List<Extension> extensions,
    String inspectedAt) {

  /** Exclusions by reason; reasons with no file are absent, as the schema says. */
  public record Excluded(int total, Map<String, Integer> byReason) {}

  public record Extension(String extension, int files) {}

  public static InspectionView of(ProjectInspection inspection) {
    // LinkedHashMap keeps the Core's order (the order of ExclusionReason), so two runs print the
    // reasons in the same order.
    Map<String, Integer> byReason = new LinkedHashMap<>();
    inspection.excluded().byReason().forEach((reason, files) -> byReason.put(reason.name(), files));
    return new InspectionView(
        inspection.projectId().toString(),
        inspection.repositoryStatus().name(),
        inspection.includedFiles(),
        inspection.includedBytes(),
        inspection.truncated(),
        new Excluded(inspection.excluded().total(), byReason),
        inspection.extensions().stream()
            .map(count -> new Extension(count.extension(), count.files()))
            .toList(),
        inspection.inspectedAt().toString());
  }
}
