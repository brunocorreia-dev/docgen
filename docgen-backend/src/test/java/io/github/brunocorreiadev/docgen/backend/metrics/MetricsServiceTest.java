package io.github.brunocorreiadev.docgen.backend.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentService;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceMetrics;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Provenance;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

class MetricsServiceTest {

  @TempDir Path temp;

  @Test
  void recordsOnboardingMilestonesOperationsQualityFrictionsAndKeepsExportAnonymous()
      throws IOException {
    Path data = temp.resolve("data");
    Path repo = Files.createDirectories(temp.resolve("SecretProjectFolder")).toRealPath();
    Files.writeString(repo.resolve("README.md"), "# Secret Internal Code\n");

    try (BackendContext backend = BackendContext.start(data)) {
      MetricsService metrics = backend.bean(MetricsService.class);
      ProjectService projects = backend.bean(ProjectService.class);
      SettingsService settings = backend.bean(SettingsService.class);
      OperationService operations = backend.bean(OperationService.class);
      DocumentService documents = backend.bean(DocumentService.class);

      // Onboarding milestones
      settings.set(Settings.AI_MODEL, "qwen2.5-coder:7b");
      ProjectInfo project = projects.create("SuperSecretProject", repo.toString());

      // Repeated milestone is recorded only once
      metrics.recordMilestoneOnce(MetricsService.MILESTONE_PROJECT_CREATED);

      // Operation + collector metrics + context report
      OperationInfo op1 =
          operations.create(project.id(), "CODE_ANALYSIS", "qwen2.5-coder:7b", null);
      operations.start(op1.id());
      OperationMetricCollector collector = new OperationMetricCollector(op1.id(), event -> {});
      collector.markStarted();
      collector.accept(new ProgressEvent(op1.id(), 0, "summarizing", 50.0));
      collector.accept(new ProgressEvent(op1.id(), 1, "retrying_invalid_output", null));
      collector.accept(new TokenEvent(op1.id(), 2, "hello"));
      collector.accept(
          new ResultEvent(
              op1.id(),
              3,
              Map.of("chunks", 3),
              new Provenance(
                  "ollama",
                  "qwen2.5-coder:7b",
                  null,
                  "code-analysis-v1",
                  "1",
                  new InferenceMetrics(1200.0, 200.0, 500, 120, 42.5))));
      operations.succeed(op1.id());
      metrics.recordOperationMetric(collector.finish());
      metrics.recordOperationContext(
          op1.id(),
          new ContextPackage.Report(
              List.of(new ContextPackage.IncludedFile("src/App.java", 1000, 2)),
              List.of(new ExcludedEntry(".env", ExclusionReason.SENSITIVE_FILE)),
              1000,
              true));

      // Cancelled operation records stage
      OperationInfo op2 = operations.create(project.id(), "CHAT", "qwen2.5-coder:7b", null);
      operations.start(op2.id());
      OperationMetricCollector cancelledCollector =
          new OperationMetricCollector(op2.id(), event -> {});
      cancelledCollector.markStarted();
      cancelledCollector.accept(new ProgressEvent(op2.id(), 0, "summarizing", null));
      operations.cancel(op2.id());
      metrics.recordOperationMetric(cancelledCollector.finish());

      // Document quality + write friction
      DocumentVersionInfo rendered =
          documents
              .saveRendered(project.id(), DocumentKind.REQUIREMENTS, "# Req\nLine 1\nLine 2\n")
              .orElseThrow();
      DocumentVersionInfo edited =
          documents.edit(rendered.documentId(), rendered.number(), "# Req\nLine 1\nChanged\n");
      assertThatThrownBy(() -> documents.apply(edited.id(), null, true))
          .isInstanceOf(WriteRefusedException.class);

      UsabilitySnapshot snapshot = metrics.snapshot();
      assertThat(snapshot.onboarding().appStarts()).isGreaterThanOrEqualTo(1);
      assertThat(snapshot.onboarding().milestones())
          .extracting(UsabilitySnapshot.Milestone::code)
          .contains(
              MetricsService.MILESTONE_MODEL_SELECTED, MetricsService.MILESTONE_PROJECT_CREATED)
          .doesNotHaveDuplicates();

      assertThat(snapshot.operations().total()).isEqualTo(2);
      assertThat(snapshot.operations().succeeded()).isEqualTo(1);
      assertThat(snapshot.operations().cancelled()).isEqualTo(1);
      assertThat(snapshot.operations().truncatedContextCount()).isEqualTo(1);
      assertThat(snapshot.operations().cancelledByStage()).containsEntry("summarizing", 1L);
      assertThat(snapshot.operations().byModel())
          .singleElement()
          .satisfies(stats -> {
            assertThat(stats.model()).isEqualTo("qwen2.5-coder:7b");
            assertThat(stats.total()).isEqualTo(2);
            assertThat(stats.succeeded()).isEqualTo(1);
            assertThat(stats.cancelled()).isEqualTo(1);
            assertThat(stats.averageRetries()).isEqualTo(0.5);
            assertThat(stats.medianTokensPerSecond()).isEqualTo(42.5);
          });

      assertThat(snapshot.quality().docsEdited()).isEqualTo(1);
      assertThat(snapshot.quality().averageEditRatio()).isGreaterThan(0.0);
      assertThat(snapshot.topFrictions())
          .extracting(UsabilitySnapshot.FrictionCount::code)
          .contains("WRITE_NOT_ALLOWED");

      // Privacy invariant: anonymized diagnostic export must never contain project name or paths.
      HardwareInfo hardware =
          new HardwareInfo(
              "Custom CPU",
              8,
              16,
              16L * 1024 * 1024 * 1024,
              8L * 1024 * 1024 * 1024,
              List.of(
                  new HardwareInfo.Gpu("RTX", "NVIDIA", OptionalLong.of(8L * 1024 * 1024 * 1024))),
              OptionalLong.of(100L * 1024 * 1024 * 1024));
      OllamaStatus ollama = new OllamaStatus(OllamaStatus.State.AVAILABLE, "ollama", "0.6.0", null);
      DiagnosticExport export = metrics.exportDiagnostics("0.1.0", hardware, ollama);
      String json = export.toJson();

      assertThat(json)
          .contains("\"schemaVersion\" : 1")
          .contains("\"ramGib\" : 16")
          .contains("\"maxGpuVramGib\" : 8")
          .contains("qwen2.5-coder:7b")
          .doesNotContain("SuperSecretProject")
          .doesNotContain("SecretProjectFolder")
          .doesNotContain("Secret Internal Code")
          .doesNotContain("src/App.java")
          .doesNotContain(repo.toString())
          .doesNotContain(data.toString());

      // Clear deletes all metrics cleanly.
      metrics.clearAll();
      UsabilitySnapshot cleared = metrics.snapshot();
      assertThat(cleared.onboarding().appStarts()).isZero();
      assertThat(cleared.onboarding().milestones()).isEmpty();
      assertThat(cleared.topFrictions()).isEmpty();
    }
  }

  @Test
  void pruneRemovesEventsOlderThanRetentionWindow() throws IOException {
    Path data = temp.resolve("data-prune");
    try (BackendContext backend = BackendContext.start(data)) {
      MetricsService metrics = backend.bean(MetricsService.class);
      JdbcTemplate jdbc = backend.bean(JdbcTemplate.class);
      Instant old = Instant.now().minus(MetricsService.RETENTION_DAYS + 5, ChronoUnit.DAYS);
      jdbc.update(
          "INSERT INTO usage_event (id, occurred_at, category, event_type, code)"
              + " VALUES (?, ?, 'FRICTION', 'USER_FRICTION', 'OLD_EVENT')",
          UUID.randomUUID(),
          old);
      metrics.recordFriction("RECENT_EVENT");

      int removed = metrics.prune();

      assertThat(removed).isGreaterThanOrEqualTo(1);
      assertThat(metrics.snapshot().topFrictions())
          .extracting(UsabilitySnapshot.FrictionCount::code)
          .contains("RECENT_EVENT")
          .doesNotContain("OLD_EVENT");
    }
  }
}
