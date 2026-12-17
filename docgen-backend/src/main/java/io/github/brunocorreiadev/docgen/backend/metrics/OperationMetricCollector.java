package io.github.brunocorreiadev.docgen.backend.metrics;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceMetrics;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Wraps an operation's stream listener to measure queue wait, TTFT, retries, cancellation stage and
 * provider inference metrics without touching individual pipelines.
 */
public final class OperationMetricCollector implements Consumer<StreamEvent> {

  private static final String RETRY_STAGE = "retrying_invalid_output";

  private final UUID operationId;
  private final long submittedNanos;
  private final Consumer<StreamEvent> delegate;
  private long startedNanos;
  private Long queueWaitMs;
  private Long ttftMs;
  private String lastStage;
  private int retryCount;
  private Integer chunks;
  private Integer promptTokens;
  private Integer completionTokens;
  private Long loadDurationMs;
  private Double tokensPerSecond;

  public OperationMetricCollector(UUID operationId, Consumer<StreamEvent> delegate) {
    this.operationId = operationId;
    this.submittedNanos = System.nanoTime();
    this.delegate = delegate;
  }

  public void markStarted() {
    this.startedNanos = System.nanoTime();
    this.queueWaitMs = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, startedNanos - submittedNanos));
  }

  @Override
  public void accept(StreamEvent event) {
    if (event instanceof ProgressEvent progress) {
      lastStage = progress.stage();
      if (RETRY_STAGE.equals(progress.stage())) {
        retryCount++;
      }
    } else if (event instanceof TokenEvent) {
      if (ttftMs == null && startedNanos > 0) {
        ttftMs = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startedNanos));
      }
    } else if (event instanceof ResultEvent result) {
      extractResultMetrics(result);
    }
    delegate.accept(event);
  }

  private void extractResultMetrics(ResultEvent result) {
    if (result.provenance() != null && result.provenance().metrics() != null) {
      InferenceMetrics metrics = result.provenance().metrics();
      promptTokens = metrics.promptTokens();
      completionTokens = metrics.completionTokens();
      loadDurationMs =
          metrics.loadDurationMs() == null ? null : Math.round(metrics.loadDurationMs());
      tokensPerSecond = metrics.tokensPerSecond();
    }
    Map<String, Object> payload = result.payload();
    if (payload != null) {
      if (payload.get("chunks") instanceof Number number) {
        chunks = number.intValue();
      }
      if (promptTokens == null && payload.get("metrics") instanceof Map<?, ?> map) {
        if (map.get("prompt_tokens") instanceof Number n) {
          promptTokens = n.intValue();
        }
        if (map.get("completion_tokens") instanceof Number n) {
          completionTokens = n.intValue();
        }
        if (map.get("load_duration_ms") instanceof Number n) {
          loadDurationMs = Math.round(n.doubleValue());
        }
        if (map.get("tokens_per_second") instanceof Number n) {
          tokensPerSecond = n.doubleValue();
        }
      }
    }
  }

  public OperationMetricInput finish() {
    Long durationMs =
        startedNanos > 0
            ? TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startedNanos))
            : null;
    return new OperationMetricInput(
        operationId,
        queueWaitMs,
        ttftMs,
        durationMs,
        lastStage,
        retryCount,
        chunks,
        promptTokens,
        completionTokens,
        loadDurationMs,
        tokensPerSecond);
  }
}
