package io.github.brunocorreiadev.docgen.backend.metrics;

import java.util.UUID;

/** Measured execution metrics of one AI operation. */
public record OperationMetricInput(
    UUID operationId,
    Long queueWaitMs,
    Long ttftMs,
    Long durationMs,
    String lastStage,
    int retryCount,
    Integer chunks,
    Integer promptTokens,
    Integer completionTokens,
    Long loadDurationMs,
    Double tokensPerSecond) {}
