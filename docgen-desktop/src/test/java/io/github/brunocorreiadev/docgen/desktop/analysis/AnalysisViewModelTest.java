package io.github.brunocorreiadev.docgen.desktop.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AnalysisComponent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AnalysisNarrative;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Dependency;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.LanguageStat;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ManifestFacts;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProjectFacts;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Technology;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.IncludedFile;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.Report;
import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.support.ViewModelTestSupport;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class AnalysisViewModelTest extends ViewModelTestSupport {

  private final ProjectInfo app = project("app");
  private final UUID operation = UUID.randomUUID();
  private final CompletableFuture<AnalysisReportInfo> result = new CompletableFuture<>();
  private volatile Consumer<StreamEvent> events;
  private volatile Optional<AnalysisReportInfo> latest = Optional.empty();
  // When set, latest() waits for it: holds a load back until the test has changed the project.
  private volatile CompletableFuture<Void> gate = CompletableFuture.completedFuture(null);

  private final AnalysisViewModel vm =
      new AnalysisViewModel(
          new AnalysisViewModel.Backend() {
            @Override
            public AiTicket<AnalysisReportInfo> analyze(
                UUID projectId, Consumer<StreamEvent> onEvent) {
              events = onEvent;
              return new AiTicket<>(operation, result);
            }

            @Override
            public Optional<AnalysisReportInfo> latest(UUID projectId) {
              gate.join();
              return latest;
            }

            @Override
            public boolean cancel(UUID operationId) {
              return true;
            }

            @Override
            public Inventory inventory(UUID projectId) {
              return new Inventory(
                  List.of(new InventoryEntry("src/App.java", 700, 0)),
                  List.of(new ExcludedEntry(".env", ExclusionReason.SENSITIVE_FILE)),
                  false);
            }
          },
          shell,
          runner,
          messages);

  @Test
  void doesNothingWithoutAProject() throws Exception {
    vm.analyze().get(5, TimeUnit.SECONDS);

    assertThat(events).isNull();
  }

  @Test
  void runsTheAnalysisAndRendersTheReport() throws Exception {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());

    vm.analyze().get(5, TimeUnit.SECONDS);
    assertThat(vm.runningProperty().get()).isEqualTo(operation);
    events.accept(new ProgressEvent(operation, 1, "chunk 1/2", 50.0));
    assertThat(vm.progressProperty().get()).isEqualTo("Step: chunk 1/2 (50%)");

    result.complete(report());
    eventually(() -> vm.runningProperty().get() == null);

    String md = vm.reportMarkdownProperty().get();
    assertThat(md)
        .contains("# Project analysis")
        .contains("with model llama3.2:3b (prompt analysis-v1)")
        .contains("A small Java service.")
        .contains("- **api**: HTTP layer (`src/api`)")
        .contains("| Java | 12 | 900 |")
        .contains("- Spring Boot (`pom.xml`)")
        .contains("- `org.springframework.boot:spring-boot-starter` 4.2.0 (compile)")
        .contains("2 files sent")
        .contains("1 secrets masked")
        .contains("- `src/App.java` (1 passages masked)")
        .contains("- `.env`: sensitive file (never sent)");
    assertThat(vm.messageProperty().get()).isEqualTo("Analysis finished.");
  }

  @Test
  void anUnavailableEngineIsAMessageNotACrash() throws Exception {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());
    vm.analyze().get(5, TimeUnit.SECONDS);

    result.completeExceptionally(new EngineUnavailableException("not running"));

    eventually(() -> vm.runningProperty().get() == null);
    assertThat(vm.messageProperty().get()).startsWith("The local engine is not available");
  }

  @Test
  void listsTheProjectFilesAsTheGuardianSeesThem() throws Exception {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());

    vm.loadInventory().get(5, TimeUnit.SECONDS);

    assertThat(vm.inventoryProperty().get().files())
        .extracting(InventoryEntry::path)
        .containsExactly("src/App.java");
    shell.setCurrentProject(null);
    eventually(() -> vm.inventoryProperty().get() == null);
  }

  @Test
  void loadsTheLatestReportWhenTheProjectChanges() {
    latest = Optional.of(report());

    shell.setCurrentProject(app);

    // The markdown is the last thing a load writes: waiting on it means the load is over.
    eventually(() -> !vm.reportMarkdownProperty().get().isEmpty());
    assertThat(vm.reportProperty().get()).isNotNull();
    shell.setCurrentProject(null);
    eventually(() -> vm.reportMarkdownProperty().get().isEmpty());
  }

  @Test
  void aLoadThatEndsAfterTheProjectChangedIsDropped() throws Exception {
    CompletableFuture<Void> release = new CompletableFuture<>();
    latest = Optional.of(report());
    gate = release;

    shell.setCurrentProject(app);
    shell.setCurrentProject(null);
    release.complete(null);

    eventually(() -> !vm.busyProperty().get());
    assertThat(vm.reportProperty().get()).isNull();
    assertThat(vm.reportMarkdownProperty().get()).isEmpty();
  }

  private AnalysisReportInfo report() {
    CodeAnalysisResult analysis =
        new CodeAnalysisResult(
            new ProjectFacts(
                List.of(new LanguageStat("Java", 12, 900)),
                List.of(
                    new ManifestFacts(
                        "pom.xml",
                        "maven",
                        "app",
                        "1.0",
                        List.of(
                            new Dependency(
                                "org.springframework.boot:spring-boot-starter",
                                "4.2.0",
                                "compile")),
                        null)),
                List.of(new Technology("Spring Boot", List.of("pom.xml")))),
            new AnalysisNarrative(
                "A small Java service.",
                "Layered.",
                List.of(new AnalysisComponent("api", "HTTP layer", List.of("src/api"))),
                List.of("No tests found.")),
            List.of("pom.xml", "src/App.java"),
            1);
    Report context =
        new Report(
            List.of(new IncludedFile("pom.xml", 300, 0), new IncludedFile("src/App.java", 700, 1)),
            List.of(new ExcludedEntry(".env", ExclusionReason.SENSITIVE_FILE)),
            1000,
            false);
    return new AnalysisReportInfo(
        UUID.randomUUID(),
        app.id(),
        operation,
        Instant.parse("2026-12-11T10:00:00Z"),
        "llama3.2:3b",
        "analysis-v1",
        analysis,
        context);
  }
}
