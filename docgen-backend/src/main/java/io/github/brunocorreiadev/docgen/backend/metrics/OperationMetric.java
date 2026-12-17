package io.github.brunocorreiadev.docgen.backend.metrics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** Performance, context-coverage and retry metrics recorded 1:1 with an {@code operation}. */
@Entity
@Table(name = "operation_metric")
class OperationMetric {

  @Id
  @Column(name = "operation_id")
  private UUID operationId;

  @Column(name = "queue_wait_ms")
  private Long queueWaitMs;

  @Column(name = "ttft_ms")
  private Long ttftMs;

  @Column(name = "duration_ms")
  private Long durationMs;

  @Column(name = "last_stage", length = 60)
  private String lastStage;

  @Column(name = "retry_count", nullable = false)
  private int retryCount;

  @Column private Integer chunks;

  @Column(name = "context_files_included")
  private Integer contextFilesIncluded;

  @Column(name = "context_files_excluded")
  private Integer contextFilesExcluded;

  @Column(name = "context_bytes")
  private Long contextBytes;

  @Column(name = "context_truncated")
  private Boolean contextTruncated;

  @Column(name = "secrets_redacted")
  private Integer secretsRedacted;

  @Column(name = "prompt_tokens")
  private Integer promptTokens;

  @Column(name = "completion_tokens")
  private Integer completionTokens;

  @Column(name = "load_duration_ms")
  private Long loadDurationMs;

  @Column(name = "tokens_per_second")
  private Double tokensPerSecond;

  protected OperationMetric() {}

  OperationMetric(UUID operationId) {
    this.operationId = operationId;
  }

  UUID operationId() {
    return operationId;
  }

  Long queueWaitMs() {
    return queueWaitMs;
  }

  Long ttftMs() {
    return ttftMs;
  }

  Long durationMs() {
    return durationMs;
  }

  String lastStage() {
    return lastStage;
  }

  int retryCount() {
    return retryCount;
  }

  Integer chunks() {
    return chunks;
  }

  Integer contextFilesIncluded() {
    return contextFilesIncluded;
  }

  Integer contextFilesExcluded() {
    return contextFilesExcluded;
  }

  Long contextBytes() {
    return contextBytes;
  }

  Boolean contextTruncated() {
    return contextTruncated;
  }

  Integer secretsRedacted() {
    return secretsRedacted;
  }

  Integer promptTokens() {
    return promptTokens;
  }

  Integer completionTokens() {
    return completionTokens;
  }

  Long loadDurationMs() {
    return loadDurationMs;
  }

  Double tokensPerSecond() {
    return tokensPerSecond;
  }

  void applyExecution(
      Long queueWaitMs,
      Long ttftMs,
      Long durationMs,
      String lastStage,
      int retryCount,
      Integer chunks,
      Integer promptTokens,
      Integer completionTokens,
      Long loadDurationMs,
      Double tokensPerSecond) {
    if (queueWaitMs != null) {
      this.queueWaitMs = queueWaitMs;
    }
    if (ttftMs != null) {
      this.ttftMs = ttftMs;
    }
    if (durationMs != null) {
      this.durationMs = durationMs;
    }
    if (lastStage != null) {
      this.lastStage = lastStage;
    }
    this.retryCount = Math.max(this.retryCount, retryCount);
    if (chunks != null) {
      this.chunks = chunks;
    }
    if (promptTokens != null) {
      this.promptTokens = promptTokens;
    }
    if (completionTokens != null) {
      this.completionTokens = completionTokens;
    }
    if (loadDurationMs != null) {
      this.loadDurationMs = loadDurationMs;
    }
    if (tokensPerSecond != null) {
      this.tokensPerSecond = tokensPerSecond;
    }
  }

  void applyContext(
      int filesIncluded, int filesExcluded, long bytes, boolean truncated, int secretsRedacted) {
    this.contextFilesIncluded = filesIncluded;
    this.contextFilesExcluded = filesExcluded;
    this.contextBytes = bytes;
    this.contextTruncated = truncated;
    this.secretsRedacted = secretsRedacted;
  }
}
