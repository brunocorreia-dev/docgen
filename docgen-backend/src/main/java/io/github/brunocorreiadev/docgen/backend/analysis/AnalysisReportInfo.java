package io.github.brunocorreiadev.docgen.backend.analysis;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisResult;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import java.time.Instant;
import java.util.UUID;

/**
 * A stored code analysis: what the model said, with the facts DocGen extracted, and which files
 * were sent (EP06).
 */
public record AnalysisReportInfo(
    UUID id,
    UUID projectId,
    UUID operationId,
    Instant createdAt,
    String model,
    String promptVersion,
    CodeAnalysisResult result,
    ContextPackage.Report context) {}
