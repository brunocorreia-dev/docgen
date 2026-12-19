package io.github.brunocorreiadev.docgen.backend.concurrency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.HardwareService;
import io.github.brunocorreiadev.docgen.backend.ai.ModelService;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisService;
import io.github.brunocorreiadev.docgen.backend.chat.ChatService;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentService;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Phase 06 criterion 4: the JavaFX thread stays free of I/O. Every service call the interface makes
 * refuses to run on the UI thread, so a view that calls one directly fails at once in development
 * instead of freezing the window for the user. Reading the AI queue is not listed: it is an
 * in-memory snapshot.
 */
class NoBlockingCallOnUiThreadTest {

  @TempDir Path temp;

  private BackendContext backend;
  private ProjectInfo project;

  @BeforeEach
  void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    project =
        backend
            .bean(ProjectService.class)
            .create("app", Files.createDirectories(temp.resolve("repo")).toString());
    ThreadGuard.registerUiThreadDetector(() -> true);
  }

  @AfterEach
  void stop() {
    ThreadGuard.clearUiThreadDetector();
    backend.close();
  }

  @Test
  void everyServiceCallOfTheInterfaceRefusesTheUiThread() {
    ProjectService projects = backend.bean(ProjectService.class);
    SettingsService settings = backend.bean(SettingsService.class);
    OperationService operations = backend.bean(OperationService.class);
    FileGuardian guardian = backend.bean(FileGuardian.class);
    ModelService models = backend.bean(ModelService.class);
    HardwareService hardware = backend.bean(HardwareService.class);
    AiOperations ai = backend.bean(AiOperations.class);
    AnalysisService analysis = backend.bean(AnalysisService.class);
    DocumentService documents = backend.bean(DocumentService.class);
    ChatService chat = backend.bean(ChatService.class);
    io.github.brunocorreiadev.docgen.backend.metrics.MetricsService metrics =
        backend.bean(io.github.brunocorreiadev.docgen.backend.metrics.MetricsService.class);
    UUID id = project.id();
    UUID other = UUID.randomUUID();

    Map<String, Runnable> calls = new LinkedHashMap<>();
    calls.put("projects.list", projects::list);
    calls.put("projects.create", () -> projects.create("x", temp.toString()));
    calls.put("projects.open", () -> projects.open(id));
    calls.put(
        "projects.setRepositoryWriteAllowed", () -> projects.setRepositoryWriteAllowed(id, true));
    calls.put("projects.remove", () -> projects.remove(id));
    calls.put("settings.get", () -> settings.get(Settings.AI_MODEL));
    calls.put("settings.set", () -> settings.set(Settings.AI_MODEL, "m"));
    calls.put("settings.getProject", () -> settings.get(id, Settings.FILES_EXCLUDE_PATTERNS));
    calls.put("operations.recent", operations::recent);
    calls.put("operations.history", () -> operations.history(id));
    calls.put("guardian.inventory", () -> guardian.inventory(project));
    calls.put("models.status", models::status);
    calls.put("models.installed", models::installed);
    calls.put("models.details", () -> models.details("m"));
    calls.put("models.delete", () -> models.delete("m", true));
    calls.put("models.pull", () -> models.pull("m", true, event -> {}));
    calls.put("models.inferenceTest", () -> models.inferenceTest("m", event -> {}));
    calls.put("hardware.read", hardware::read);
    calls.put("ai.cancel", () -> ai.cancel(other));
    calls.put("analysis.analyze", () -> analysis.analyze(id, null, event -> {}));
    calls.put("analysis.latest", () -> analysis.latest(id));
    calls.put("analysis.reports", () -> analysis.reports(id));
    calls.put(
        "documents.generate", () -> documents.generate(id, DocumentKind.README, null, event -> {}));
    calls.put("documents.documents", () -> documents.documents(id));
    calls.put("documents.versions", () -> documents.versions(other));
    calls.put("documents.content", () -> documents.content(other));
    calls.put("documents.edit", () -> documents.edit(other, 1, "x"));
    calls.put("documents.diff", () -> documents.diff(other, other));
    calls.put("documents.previewApply", () -> documents.previewApply(other));
    calls.put("documents.apply", () -> documents.apply(other, null, true));
    calls.put("documents.existingExport", () -> documents.existingExport(other, temp));
    calls.put("documents.export", () -> documents.export(other, temp, null, true));
    calls.put("documents.importFromRepository", () -> documents.importFromRepository(other));
    calls.put("chat.start", () -> chat.start(id, "t"));
    calls.put("chat.rename", () -> chat.rename(other, "t"));
    calls.put("chat.delete", () -> chat.delete(other));
    calls.put("chat.conversations", () -> chat.conversations(id));
    calls.put("chat.messages", () -> chat.messages(other));
    calls.put("chat.send", () -> chat.send(other, "hello", null, event -> {}));
    calls.put("metrics.snapshot", metrics::snapshot);
    calls.put("metrics.clearAll", metrics::clearAll);
    calls.put("metrics.prune", metrics::prune);

    calls.forEach((name, call) ->
        assertThat(catchThrowable(call::run))
            .as(name)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("must not run on the UI thread"));
  }
}
