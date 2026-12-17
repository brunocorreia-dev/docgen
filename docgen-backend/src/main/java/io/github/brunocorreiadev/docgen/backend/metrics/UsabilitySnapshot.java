package io.github.brunocorreiadev.docgen.backend.metrics;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Aggregated local usability, AI reliability and performance snapshot.
 *
 * <p>Structurally privacy-safe (P2/P5): contains only counts, durations, stable event codes and
 * model identifiers — never project names, file paths, prompts or source code.
 */
public record UsabilitySnapshot(
    Instant generatedAt,
    OnboardingSummary onboarding,
    OperationsSummary operations,
    QualitySummary quality,
    List<FrictionCount> topFrictions) {

  public record Milestone(String code, Instant reachedAt, long elapsedSeconds) {}

  public record OnboardingSummary(
      long appStarts,
      Long medianStartupMs,
      Long medianEngineReadyMs,
      long engineRestarts,
      List<Milestone> milestones) {}

  public record ModelStats(
      String model,
      long total,
      long succeeded,
      long failed,
      long cancelled,
      double averageRetries,
      Long medianTtftMs,
      Long medianDurationMs,
      Double medianTokensPerSecond) {

    public double successRate() {
      return total == 0 ? 0.0 : (succeeded * 100.0) / total;
    }
  }

  public record OperationsSummary(
      long total,
      long succeeded,
      long failed,
      long cancelled,
      long truncatedContextCount,
      List<ModelStats> byModel,
      Map<String, Long> cancelledByStage) {}

  public record QualitySummary(
      long docsGenerated,
      long docsApplied,
      long docsExported,
      long docsEdited,
      Double averageEditRatio,
      long reqReviews,
      long reqFindings,
      long reqSuggestions,
      long reqSuggestionsAccepted,
      long reqDocsRendered) {

    public Double docAdoptionRate() {
      return docsGenerated == 0 ? null : ((docsApplied + docsExported) * 100.0) / docsGenerated;
    }

    public Double suggestionAcceptanceRate() {
      return reqSuggestions == 0 ? null : (reqSuggestionsAccepted * 100.0) / reqSuggestions;
    }
  }

  public record FrictionCount(String code, long count) {}
}
