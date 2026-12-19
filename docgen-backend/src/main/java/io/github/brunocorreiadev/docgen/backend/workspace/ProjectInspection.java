package io.github.brunocorreiadev.docgen.backend.workspace;

import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What DocGen may read in a project's repository, without any file content (B2-T7).
 *
 * <p>Shaped like the {@code ProjectInspection} schema of the local API (docs/api/openapi.yaml), so
 * the CLI and the API present the same numbers.
 *
 * @param repositoryStatus when not {@code AVAILABLE}, nothing was walked and every count is zero
 * @param includedBytes total size on disk of the included files
 * @param truncated whether a limit of the file guardian stopped the walk early
 * @param extensions included files per extension, most frequent first, at most {@link
 *     ProjectInspectionService#MAX_EXTENSIONS}; files without an extension count under {@code ""}
 */
public record ProjectInspection(
    UUID projectId,
    RepositoryStatus repositoryStatus,
    int includedFiles,
    long includedBytes,
    boolean truncated,
    Exclusions excluded,
    List<ExtensionCount> extensions,
    Instant inspectedAt) {

  public ProjectInspection {
    extensions = List.copyOf(extensions);
  }

  /**
   * Paths left out, by reason.
   *
   * @param byReason only reasons with at least one path, in the order of {@link ExclusionReason}
   */
  public record Exclusions(int total, Map<ExclusionReason, Integer> byReason) {}

  public record ExtensionCount(String extension, int files) {}
}
