package io.github.brunocorreiadev.docgen.backend.requirements;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.RequirementsReviewResult;
import java.time.Instant;
import java.util.UUID;

/** A stored review of the requirements: what the model found, and with which model and prompt. */
public record RequirementReviewInfo(
    UUID id,
    UUID projectId,
    UUID operationId,
    Instant createdAt,
    String model,
    String promptVersion,
    RequirementsReviewResult result) {}
