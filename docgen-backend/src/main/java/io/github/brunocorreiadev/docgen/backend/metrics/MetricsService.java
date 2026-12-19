package io.github.brunocorreiadev.docgen.backend.metrics;

import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.FrictionCount;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.Milestone;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.ModelStats;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.OnboardingSummary;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.OperationsSummary;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.QualitySummary;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Local-only usability, AI reliability and performance metrics (P1/P2/P5/P6).
 *
 * <p>Recording methods are best effort: a metric write failure is logged at debug level and never
 * interrupts a user action. No source code, file paths, project names or prompts are ever stored.
 */
@Service
public class MetricsService {

  public static final int RETENTION_DAYS = 90;
  public static final int MAX_USAGE_EVENTS = 5_000;
  public static final int TOP_FRICTIONS_LIMIT = 10;

  public static final String MILESTONE_OLLAMA_OK = "OLLAMA_OK";
  public static final String MILESTONE_MODEL_SELECTED = "MODEL_SELECTED";
  public static final String MILESTONE_PROJECT_CREATED = "PROJECT_CREATED";
  public static final String MILESTONE_FIRST_ANALYSIS = "FIRST_ANALYSIS";
  public static final String MILESTONE_FIRST_DOC = "FIRST_DOC";
  public static final String MILESTONE_FIRST_APPLY = "FIRST_APPLY";

  private static final int MAX_CODE_LENGTH = 60;
  private static final Pattern SAFE_CODE = Pattern.compile("[A-Za-z0-9_.:-]{1,60}");
  private static final Logger log = LoggerFactory.getLogger(MetricsService.class);

  private final OperationMetricRepository operationMetrics;
  private final UsageEventRepository usageEvents;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transactions;
  private final Clock clock;

  MetricsService(
      OperationMetricRepository operationMetrics,
      UsageEventRepository usageEvents,
      JdbcTemplate jdbc,
      TransactionTemplate transactions,
      Clock clock) {
    this.operationMetrics = operationMetrics;
    this.usageEvents = usageEvents;
    this.jdbc = jdbc;
    this.transactions = transactions;
    this.clock = clock;
  }

  /** Records one local usage event. Never throws to callers. */
  public void recordEvent(
      UsageEventCategory category,
      UsageEventType type,
      String code,
      String model,
      Long numericValue,
      Long secondaryValue) {
    try {
      Objects.requireNonNull(category, "category");
      Objects.requireNonNull(type, "type");
      String safeCode = sanitizeCode(code);
      String safeModel = sanitizeModel(model);
      transactions.executeWithoutResult(status ->
          usageEvents.saveAndFlush(
              new UsageEvent(
                  UUID.randomUUID(),
                  clock.instant(),
                  category,
                  type,
                  safeCode,
                  safeModel,
                  numericValue,
                  secondaryValue)));
    } catch (RuntimeException e) {
      log.debug("Could not record usage event {}: {}", type, e.getMessage());
    }
  }

  /** Records an onboarding milestone at most once per installation, with elapsed seconds. */
  public void recordMilestoneOnce(String milestoneCode) {
    String safeCode = sanitizeCode(milestoneCode);
    if (safeCode == null) {
      return;
    }
    try {
      transactions.executeWithoutResult(status -> {
        if (usageEvents.existsByEventTypeAndCode(UsageEventType.MILESTONE_REACHED, safeCode)) {
          return;
        }
        Instant now = clock.instant();
        long elapsedSeconds =
            usageEvents
                .findFirstByEventTypeOrderByOccurredAtAsc(UsageEventType.APP_STARTED)
                .map(first -> Math.max(0L, Duration.between(first.occurredAt(), now).toSeconds()))
                .orElse(0L);
        usageEvents.saveAndFlush(
            new UsageEvent(
                UUID.randomUUID(),
                now,
                UsageEventCategory.ONBOARDING,
                UsageEventType.MILESTONE_REACHED,
                safeCode,
                null,
                elapsedSeconds,
                null));
      });
    } catch (RuntimeException e) {
      log.debug("Could not record milestone {}: {}", safeCode, e.getMessage());
    }
  }

  /** Records a recoverable user-facing friction event using a stable code only. */
  public void recordFriction(String code) {
    String safeCode = sanitizeCode(code);
    if (safeCode == null) {
      return;
    }
    recordEvent(
        UsageEventCategory.FRICTION, UsageEventType.USER_FRICTION, safeCode, null, null, null);
  }

  /** Records or updates execution metrics for an operation. Never throws to callers. */
  public void recordOperationMetric(OperationMetricInput input) {
    if (input == null || input.operationId() == null) {
      return;
    }
    try {
      transactions.executeWithoutResult(status -> {
        OperationMetric metric =
            operationMetrics
                .findById(input.operationId())
                .orElseGet(() -> new OperationMetric(input.operationId()));
        metric.applyExecution(
            input.queueWaitMs(),
            input.ttftMs(),
            input.durationMs(),
            sanitizeCode(input.lastStage()),
            Math.max(0, input.retryCount()),
            input.chunks(),
            input.promptTokens(),
            input.completionTokens(),
            input.loadDurationMs(),
            input.tokensPerSecond());
        operationMetrics.saveAndFlush(metric);
      });
    } catch (RuntimeException e) {
      log.debug(
          "Could not record operation metric for {}: {}", input.operationId(), e.getMessage());
    }
  }

  /** Records context-package coverage metrics for an operation. Never throws to callers. */
  public void recordOperationContext(UUID operationId, ContextPackage.Report report) {
    if (operationId == null || report == null) {
      return;
    }
    try {
      int secretsRedacted = report.redactions();
      transactions.executeWithoutResult(status -> {
        OperationMetric metric =
            operationMetrics
                .findById(operationId)
                .orElseGet(() -> new OperationMetric(operationId));
        metric.applyContext(
            report.included().size(),
            report.excluded().size(),
            report.bytes(),
            report.truncated(),
            secretsRedacted);
        operationMetrics.saveAndFlush(metric);
      });
    } catch (RuntimeException e) {
      log.debug("Could not record context metric for {}: {}", operationId, e.getMessage());
    }
  }

  /** Removes old events beyond retention window and row cap. */
  public int prune() {
    ThreadGuard.requireNotUiThread("prune usage metrics");
    return Objects.requireNonNullElse(
        transactions.execute(status -> {
          Instant cutoff = clock.instant().minus(RETENTION_DAYS, ChronoUnit.DAYS);
          long removedOld = usageEvents.deleteByOccurredAtBefore(cutoff);
          int removedExcess =
              jdbc.update(
                  """
                  DELETE FROM usage_event
                  WHERE id IN (
                    SELECT id FROM usage_event
                    ORDER BY occurred_at DESC
                    OFFSET ?
                  )
                  """,
                  MAX_USAGE_EVENTS);
          return (int) removedOld + removedExcess;
        }),
        0);
  }

  /** Deletes all locally stored metrics on explicit user request. */
  public void clearAll() {
    ThreadGuard.requireNotUiThread("clear usability metrics");
    transactions.executeWithoutResult(status -> {
      usageEvents.deleteAllInBatch();
      operationMetrics.deleteAllInBatch();
    });
  }

  /** Computes the current local usability and reliability summary without reading CLOBs. */
  public UsabilitySnapshot snapshot() {
    ThreadGuard.requireNotUiThread("read usability metrics");
    return transactions.execute(status -> {
      List<UsageEvent> events = usageEvents.findAllByOrderByOccurredAtAsc();
      List<OperationRow> opRows = loadOperations();
      return new UsabilitySnapshot(
          clock.instant(),
          buildOnboarding(events),
          buildOperations(opRows),
          buildQuality(events),
          buildTopFrictions(events));
    });
  }

  /** Builds the anonymized diagnostic export from current metrics and coarse machine info. */
  public DiagnosticExport exportDiagnostics(
      String appVersion, HardwareInfo hardware, OllamaStatus ollama) {
    return DiagnosticExport.of(appVersion, hardware, ollama, snapshot());
  }

  private List<OperationRow> loadOperations() {
    return jdbc.query(
        """
        SELECT o.state, o.model,
               m.ttft_ms, m.duration_ms, m.last_stage, m.retry_count,
               m.context_truncated, m.tokens_per_second
        FROM operation o
        LEFT JOIN operation_metric m ON m.operation_id = o.id
        """,
        (rs, rowNum) ->
            new OperationRow(
                rs.getString("state"),
                rs.getString("model"),
                nullableLong(rs.getObject("ttft_ms")),
                nullableLong(rs.getObject("duration_ms")),
                rs.getString("last_stage"),
                rs.getObject("retry_count") == null ? 0 : rs.getInt("retry_count"),
                Boolean.TRUE.equals(rs.getObject("context_truncated")),
                nullableDouble(rs.getObject("tokens_per_second"))));
  }

  private record OperationRow(
      String state,
      String model,
      Long ttftMs,
      Long durationMs,
      String lastStage,
      int retryCount,
      boolean contextTruncated,
      Double tokensPerSecond) {}

  private static OnboardingSummary buildOnboarding(List<UsageEvent> events) {
    List<Long> startupTimes = new ArrayList<>();
    List<Long> engineReadyTimes = new ArrayList<>();
    long engineRestarts = 0;
    Map<String, Milestone> milestones = new LinkedHashMap<>();

    for (UsageEvent event : events) {
      switch (event.eventType()) {
        case APP_STARTED -> {
          if (event.numericValue() != null) {
            startupTimes.add(event.numericValue());
          }
        }
        case ENGINE_READY -> {
          if (event.numericValue() != null) {
            engineReadyTimes.add(event.numericValue());
          }
        }
        case ENGINE_RESTARTED -> engineRestarts++;
        case MILESTONE_REACHED -> {
          if (event.code() != null && !milestones.containsKey(event.code())) {
            milestones.put(
                event.code(),
                new Milestone(
                    event.code(),
                    event.occurredAt(),
                    event.numericValue() == null ? 0L : event.numericValue()));
          }
        }
        default -> {
          // Other categories handled elsewhere.
        }
      }
    }
    return new OnboardingSummary(
        startupTimes.size(),
        medianLong(startupTimes),
        medianLong(engineReadyTimes),
        engineRestarts,
        List.copyOf(milestones.values()));
  }

  private static OperationsSummary buildOperations(List<OperationRow> rows) {
    long total = 0;
    long succeeded = 0;
    long failed = 0;
    long cancelled = 0;
    long truncatedContext = 0;
    Map<String, ModelAccumulator> byModel = new LinkedHashMap<>();
    Map<String, Long> cancelledByStage = new LinkedHashMap<>();

    for (OperationRow row : rows) {
      total++;
      switch (row.state()) {
        case "SUCCEEDED" -> succeeded++;
        case "FAILED" -> failed++;
        case "CANCELLED" -> {
          cancelled++;
          String stage = row.lastStage() == null ? "queued_or_unknown" : row.lastStage();
          cancelledByStage.merge(stage, 1L, Long::sum);
        }
        default -> {
          // PENDING or RUNNING still in flight.
        }
      }
      if (row.contextTruncated()) {
        truncatedContext++;
      }
      if (row.model() != null && !row.model().isBlank()) {
        byModel.computeIfAbsent(row.model(), ModelAccumulator::new).add(row);
      }
    }

    List<ModelStats> modelStats =
        byModel.values().stream()
            .map(ModelAccumulator::toStats)
            .sorted(
                Comparator.comparingLong(ModelStats::total)
                    .reversed()
                    .thenComparing(ModelStats::model))
            .toList();

    return new OperationsSummary(
        total,
        succeeded,
        failed,
        cancelled,
        truncatedContext,
        modelStats,
        Map.copyOf(cancelledByStage));
  }

  private static QualitySummary buildQuality(List<UsageEvent> events) {
    long docsGenerated = 0;
    long docsApplied = 0;
    long docsExported = 0;
    long docsEdited = 0;
    double editRatioSum = 0.0;
    long editRatioCount = 0;
    long reqReviews = 0;
    long reqFindings = 0;
    long reqSuggestions = 0;
    long reqSuggestionsAccepted = 0;
    long reqDocsRendered = 0;

    for (UsageEvent event : events) {
      switch (event.eventType()) {
        case DOC_GENERATED -> docsGenerated++;
        case DOC_APPLIED -> docsApplied++;
        case DOC_EXPORTED -> docsExported++;
        case DOC_EDITED -> {
          docsEdited++;
          if (event.numericValue() != null
              && event.secondaryValue() != null
              && event.secondaryValue() > 0) {
            double ratio =
                Math.min(1.0, (double) event.numericValue() / (double) event.secondaryValue());
            editRatioSum += ratio;
            editRatioCount++;
          }
        }
        case REQ_REVIEW_DONE -> {
          reqReviews++;
          if (event.numericValue() != null) {
            reqFindings += event.numericValue();
          }
          if (event.secondaryValue() != null) {
            reqSuggestions += event.secondaryValue();
          }
        }
        case REQ_SUGGESTION_ACCEPTED -> reqSuggestionsAccepted++;
        case REQ_DOC_RENDERED -> reqDocsRendered++;
        default -> {
          // Handled in other sections.
        }
      }
    }

    Double averageEditRatio =
        editRatioCount == 0 ? null : round1((editRatioSum / editRatioCount) * 100.0);

    return new QualitySummary(
        docsGenerated,
        docsApplied,
        docsExported,
        docsEdited,
        averageEditRatio,
        reqReviews,
        reqFindings,
        reqSuggestions,
        reqSuggestionsAccepted,
        reqDocsRendered);
  }

  private static List<FrictionCount> buildTopFrictions(List<UsageEvent> events) {
    Map<String, Long> counts = new LinkedHashMap<>();
    for (UsageEvent event : events) {
      if (event.eventType() == UsageEventType.USER_FRICTION && event.code() != null) {
        counts.merge(event.code(), 1L, Long::sum);
      }
    }
    return counts.entrySet().stream()
        .sorted(
            Map.Entry.<String, Long>comparingByValue()
                .reversed()
                .thenComparing(Map.Entry.comparingByKey()))
        .limit(TOP_FRICTIONS_LIMIT)
        .map(entry -> new FrictionCount(entry.getKey(), entry.getValue()))
        .toList();
  }

  private static final class ModelAccumulator {
    final String model;
    long total;
    long succeeded;
    long failed;
    long cancelled;
    long retrySum;
    final List<Long> ttfts = new ArrayList<>();
    final List<Long> durations = new ArrayList<>();
    final List<Double> tps = new ArrayList<>();

    ModelAccumulator(String model) {
      this.model = model;
    }

    void add(OperationRow row) {
      total++;
      switch (row.state()) {
        case "SUCCEEDED" -> succeeded++;
        case "FAILED" -> failed++;
        case "CANCELLED" -> cancelled++;
        default -> {
          // Active state.
        }
      }
      retrySum += row.retryCount();
      if (row.ttftMs() != null) {
        ttfts.add(row.ttftMs());
      }
      if (row.durationMs() != null) {
        durations.add(row.durationMs());
      }
      if (row.tokensPerSecond() != null) {
        tps.add(row.tokensPerSecond());
      }
    }

    ModelStats toStats() {
      double avgRetries = total == 0 ? 0.0 : round2((double) retrySum / total);
      return new ModelStats(
          model,
          total,
          succeeded,
          failed,
          cancelled,
          avgRetries,
          medianLong(ttfts),
          medianLong(durations),
          medianDouble(tps));
    }
  }

  static Long medianLong(List<Long> values) {
    if (values.isEmpty()) {
      return null;
    }
    List<Long> sorted = new ArrayList<>(values);
    sorted.sort(Long::compareTo);
    int mid = sorted.size() / 2;
    return sorted.size() % 2 == 1 ? sorted.get(mid) : (sorted.get(mid - 1) + sorted.get(mid)) / 2;
  }

  static Double medianDouble(List<Double> values) {
    if (values.isEmpty()) {
      return null;
    }
    List<Double> sorted = new ArrayList<>(values);
    sorted.sort(Double::compareTo);
    int mid = sorted.size() / 2;
    double raw =
        sorted.size() % 2 == 1 ? sorted.get(mid) : (sorted.get(mid - 1) + sorted.get(mid)) / 2.0;
    return round1(raw);
  }

  static String sanitizeCode(String code) {
    if (code == null || code.isBlank()) {
      return null;
    }
    String trimmed = code.strip();
    if (trimmed.length() > MAX_CODE_LENGTH) {
      trimmed = trimmed.substring(0, MAX_CODE_LENGTH);
    }
    if (!SAFE_CODE.matcher(trimmed).matches()) {
      String cleaned = trimmed.replaceAll("[^A-Za-z0-9_.:-]", "_");
      return cleaned.isBlank() ? null : cleaned.toUpperCase(Locale.ROOT);
    }
    return trimmed;
  }

  private static String sanitizeModel(String model) {
    if (model == null || model.isBlank()) {
      return null;
    }
    String trimmed = model.strip();
    return Settings.MODEL_NAME.matcher(trimmed).matches() ? trimmed : null;
  }

  private static Long nullableLong(Object value) {
    return value instanceof Number number ? number.longValue() : null;
  }

  private static Double nullableDouble(Object value) {
    return value instanceof Number number ? number.doubleValue() : null;
  }

  private static double round1(double value) {
    return Math.round(value * 10.0) / 10.0;
  }

  private static double round2(double value) {
    return Math.round(value * 100.0) / 100.0;
  }
}
