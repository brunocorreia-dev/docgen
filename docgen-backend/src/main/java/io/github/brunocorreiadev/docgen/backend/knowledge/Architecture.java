package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * What DocGen knows about how a project is built.
 *
 * @param generatedAt when the map was computed; it is computed again only when a file changed
 * @param stale whether the repository could not be read now, so the map may no longer be true
 * @param analysis the latest AI analysis, whose narrative explains the map; it has its own date
 */
public record Architecture(
    UUID projectId,
    ProjectMap map,
    Instant generatedAt,
    boolean stale,
    Optional<AnalysisReportInfo> analysis) {}
