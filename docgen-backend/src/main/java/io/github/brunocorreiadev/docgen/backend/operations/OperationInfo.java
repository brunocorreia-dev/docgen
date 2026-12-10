package io.github.brunocorreiadev.docgen.backend.operations;

import java.time.Instant;
import java.util.UUID;

/** An operation as the rest of the application sees it. Nullable fields are null until known. */
public record OperationInfo(
    UUID id,
    UUID projectId,
    String type,
    OperationState state,
    Instant createdAt,
    Instant startedAt,
    Instant finishedAt,
    String model,
    String parameters,
    String errorCode,
    String errorMessage) {}
