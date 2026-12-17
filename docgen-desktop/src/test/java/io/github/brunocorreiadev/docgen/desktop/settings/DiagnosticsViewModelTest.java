package io.github.brunocorreiadev.docgen.desktop.settings;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.FrictionCount;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.Milestone;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.ModelStats;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.OnboardingSummary;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.OperationsSummary;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.QualitySummary;
import io.github.brunocorreiadev.docgen.desktop.support.ViewModelTestSupport;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DiagnosticsViewModelTest extends ViewModelTestSupport {

  private final AtomicBoolean cleared = new AtomicBoolean();
  private final AtomicReference<Path> exportedPath = new AtomicReference<>();

  private UsabilitySnapshot sample() {
    if (cleared.get()) {
      return new UsabilitySnapshot(
          Instant.parse("2026-12-16T12:00:00Z"),
          new OnboardingSummary(0, null, null, 0, List.of()),
          new OperationsSummary(0, 0, 0, 0, 0, List.of(), Map.of()),
          new QualitySummary(0, 0, 0, 0, null, 0, 0, 0, 0, 0),
          List.of());
    }
    return new UsabilitySnapshot(
        Instant.parse("2026-12-16T12:00:00Z"),
        new OnboardingSummary(
            3,
            1200L,
            2400L,
            0,
            List.of(new Milestone("PROJECT_CREATED", Instant.parse("2026-12-16T10:00:00Z"), 45))),
        new OperationsSummary(
            4,
            3,
            0,
            1,
            1,
            List.of(new ModelStats("qwen2.5-coder:7b", 4, 3, 0, 1, 0.25, 450L, 3200L, 38.5)),
            Map.of("summarizing", 1L)),
        new QualitySummary(2, 1, 0, 1, 20.0, 1, 3, 2, 1, 1),
        List.of(new FrictionCount("WRITE_NOT_ALLOWED", 2)));
  }

  private final DiagnosticsViewModel vm =
      new DiagnosticsViewModel(
          new DiagnosticsViewModel.Backend() {
            @Override
            public UsabilitySnapshot snapshot() {
              return sample();
            }

            @Override
            public String exportJson() {
              return "{\"schemaVersion\":1}";
            }

            @Override
            public Optional<String> existingExport(Path directory) {
              return Optional.empty();
            }

            @Override
            public Path export(
                Path directory, String json, String expectedSha256, boolean confirmed) {
              Path target = directory.resolve(DiagnosticsViewModel.EXPORT_FILE_NAME);
              exportedPath.set(target);
              return target;
            }

            @Override
            public void clearAll() {
              cleared.set(true);
            }
          },
          runner,
          messages);

  @Test
  void loadsSummaryAndModelTable() throws Exception {
    vm.refresh().get(5, TimeUnit.SECONDS);

    assertThat(vm.models()).hasSize(1);
    assertThat(vm.models().getFirst().model()).isEqualTo("qwen2.5-coder:7b");
    assertThat(vm.summaryProperty().get()).contains("1200 ms").contains("WRITE_NOT_ALLOWED (2)");
  }

  @Test
  void previewsAndExportsOnlyWhenConfirmed() throws Exception {
    vm.prepareExport().get(5, TimeUnit.SECONDS);
    assertThat(vm.exportPreviewProperty().get()).isEqualTo("{\"schemaVersion\":1}");

    vm.export(Path.of("/tmp/out"), null, false).get(5, TimeUnit.SECONDS);
    assertThat(exportedPath.get()).isNull();

    vm.export(Path.of("/tmp/out"), null, true).get(5, TimeUnit.SECONDS);
    assertThat(exportedPath.get()).isEqualTo(Path.of("/tmp/out/docgen-diagnostics.json"));
  }

  @Test
  void clearsOnlyWhenConfirmed() throws Exception {
    vm.refresh().get(5, TimeUnit.SECONDS);
    vm.clear(false).get(5, TimeUnit.SECONDS);
    assertThat(cleared.get()).isFalse();

    vm.clear(true).get(5, TimeUnit.SECONDS);
    assertThat(cleared.get()).isTrue();
    assertThat(vm.models()).isEmpty();
  }
}
