package io.github.brunocorreiadev.docgen.backend.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.IncludedFile;
import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Code analysis from the project to the stored report (EP06, D-21). */
class AnalysisServiceTest {

  @TempDir Path temp;

  static Path sampleRepository(Path temp) throws IOException {
    Path repo = Files.createDirectories(temp.resolve("repo"));
    Files.writeString(
        repo.resolve("pom.xml"),
        "<project><groupId>org.example</groupId><artifactId>sample</artifactId>"
            + "<version>1.0.0</version></project>");
    Files.createDirectories(repo.resolve("src/main/java/org/example"));
    Files.writeString(
        repo.resolve("src/main/java/org/example/App.java"), "package org.example;\nclass App {}\n");
    Files.writeString(repo.resolve("config.yml"), "password: real-secret-value\n");
    Files.writeString(repo.resolve(".env"), "TOKEN=abc\n");
    return repo;
  }

  @Test
  void analyzesAndStoresTheReportWithTheContextReport() throws IOException {
    Path repo = sampleRepository(temp);
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      ProjectInfo project = backend.bean(ProjectService.class).create("Sample", repo.toString());
      AnalysisService analysis = backend.bean(AnalysisService.class);

      AnalysisReportInfo report =
          analysis
              .analyze(project.id(), null, null)
              .result()
              .orTimeout(30, TimeUnit.SECONDS)
              .join();

      assertThat(report.model()).isEqualTo(AiTestBackend.MODEL);
      assertThat(report.promptVersion()).isEqualTo("code-analysis-v1");
      assertThat(report.result().facts().technologies()).extracting("name").contains("Maven");
      assertThat(report.result().narrative().summary()).isNotBlank();
      assertThat(report.context().included())
          .extracting(IncludedFile::path)
          .contains("pom.xml", "config.yml")
          .doesNotContain(".env");
      assertThat(report.context().excluded())
          .contains(new ExcludedEntry(".env", ExclusionReason.SENSITIVE_FILE));
      assertThat(report.context().redactions()).isEqualTo(1);
      assertThat(analysis.reports(project.id())).containsExactly(report);
      assertThat(analysis.latest(project.id())).contains(report);
      assertThat(backend.bean(OperationService.class).get(report.operationId()).state())
          .isEqualTo(OperationState.SUCCEEDED);
    }
  }

  @Test
  void needsAModel() throws IOException {
    Path repo = sampleRepository(temp);
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      backend.bean(SettingsService.class).set(Settings.AI_MODEL, "");
      ProjectInfo project = backend.bean(ProjectService.class).create("Sample", repo.toString());

      assertThatThrownBy(
              () -> backend.bean(AnalysisService.class).analyze(project.id(), null, null))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("No model");
    }
  }

  @Test
  void removingTheProjectRemovesItsReports() throws IOException {
    Path repo = sampleRepository(temp);
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      ProjectService projects = backend.bean(ProjectService.class);
      ProjectInfo project = projects.create("Sample", repo.toString());
      AnalysisService analysis = backend.bean(AnalysisService.class);
      analysis.analyze(project.id(), null, null).result().orTimeout(30, TimeUnit.SECONDS).join();

      projects.remove(project.id());

      assertThat(analysis.reports(project.id())).isEmpty();
    }
  }
}
