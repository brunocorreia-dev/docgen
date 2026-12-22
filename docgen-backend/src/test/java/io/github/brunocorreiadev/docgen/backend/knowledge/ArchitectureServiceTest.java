package io.github.brunocorreiadev.docgen.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisService;
import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException.Reason;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Module;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/** The stored map of a real repository on disk, with the real guardian and database (B6-T3). */
class ArchitectureServiceTest {

  @TempDir Path temp;

  private Path repo;

  @BeforeEach
  void createRepository() throws IOException {
    repo = Files.createDirectories(temp.resolve("repo"));
    write("package.json", "{\"name\":\"shop\",\"dependencies\":{\"react\":\"19\"}}");
    write("README.md", "# Shop\n");
  }

  private Path write(String path, String content) throws IOException {
    Path file = repo.resolve(path);
    Files.createDirectories(file.getParent());
    return Files.writeString(file, content);
  }

  private UUID register(BackendContext backend) {
    return backend.bean(ProjectService.class).create("Shop", repo.toString()).id();
  }

  private static int snapshots(BackendContext backend) {
    return backend
        .bean(JdbcTemplate.class)
        .queryForObject("SELECT COUNT(*) FROM knowledge_snapshot", Integer.class);
  }

  @Test
  void theMapIsComputedAgainOnlyWhenAFileChanges() throws IOException {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      UUID project = register(backend);
      ArchitectureService service = backend.bean(ArchitectureService.class);

      Architecture first = service.get(project, false);
      assertThat(first.map().modules()).extracting(Module::name).containsExactly("shop");
      assertThat(first.stale()).isFalse();
      assertThat(first.analysis()).isEmpty();
      // Same answer, same date: read back from the database, not computed.
      assertThat(service.get(project, false)).isEqualTo(first);

      write("api/pyproject.toml", "[project]\nname = \"api\"\n");
      Architecture second = service.get(project, false);
      assertThat(second.map().modules()).extracting(Module::name).containsExactly("api", "shop");
      assertThat(second.generatedAt()).isAfter(first.generatedAt());
      assertThat(snapshots(backend)).isOne();
    }
  }

  @Test
  void refreshSeesAChangeThatKeptSizeAndDate() throws IOException {
    Path manifest = repo.resolve("package.json");
    FileTime date = FileTime.from(Instant.parse("2026-01-01T00:00:00Z"));
    Files.setLastModifiedTime(manifest, date);
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      UUID project = register(backend);
      ArchitectureService service = backend.bean(ArchitectureService.class);
      service.get(project, false);

      write("package.json", Files.readString(manifest).replace("shop", "SHOP"));
      Files.setLastModifiedTime(manifest, date);

      assertThat(service.get(project, false).map().modules().getFirst().name()).isEqualTo("shop");
      assertThat(service.get(project, true).map().modules().getFirst().name()).isEqualTo("SHOP");
    }
  }

  @Test
  void theStoredMapAnswersWhileTheRepositoryIsAway() throws IOException {
    UUID project;
    Architecture before;
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      project = register(backend);
      before = backend.bean(ArchitectureService.class).get(project, false);
    }
    Path away = temp.resolve("away");
    Files.move(repo, away);
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      ArchitectureService service = backend.bean(ArchitectureService.class);

      Architecture stale = service.get(project, true);

      assertThat(stale.stale()).isTrue();
      assertThat(stale.map()).isEqualTo(before.map());
      assertThat(stale.generatedAt()).isEqualTo(before.generatedAt());

      // A map in another format cannot be trusted, and there is nothing to compute it from.
      backend.bean(JdbcTemplate.class).update("UPDATE knowledge_snapshot SET format = 0");
      assertThatExceptionOfType(KnowledgeException.class)
          .isThrownBy(() -> service.get(project, false))
          .returns(Reason.REPOSITORY_UNAVAILABLE, KnowledgeException::reason);

      Files.move(away, repo);
      assertThat(service.get(project, false).stale()).isFalse();
    }
  }

  @Test
  void whatTheGuardianLeavesOutIsNotOnTheMap() throws IOException {
    write(".gitignore", "private/\n");
    write("private/package.json", "{\"name\":\"hidden\"}");
    write("node_modules/react/package.json", "{\"name\":\"react\"}");
    write("secrets/package.json", "{\"name\":\"rules\"}");
    write("docs/token.md", "# token=ghp_" + "a1B2c3D4e5F6g7H8i9J0k1L2m3N4o5P6q7R8\n");
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      UUID project = register(backend);
      backend.bean(SettingsService.class).set(project, Settings.FILES_EXCLUDE_PATTERNS, "secrets/");

      Architecture architecture = backend.bean(ArchitectureService.class).get(project, false);

      assertThat(architecture.map().modules()).extracting(Module::name).containsExactly("shop");
      assertThat(architecture.map().toString()).contains("[REDACTED]").doesNotContain("ghp_");
      assertThat(
              backend
                  .bean(JdbcTemplate.class)
                  .queryForObject("SELECT content FROM knowledge_snapshot", String.class))
          .doesNotContain("hidden", "ghp_");
    }
  }

  @Test
  void removingTheProjectRemovesItsMap() throws IOException {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      UUID project = register(backend);
      ArchitectureService service = backend.bean(ArchitectureService.class);
      service.get(project, false);

      backend.bean(ProjectService.class).remove(project);

      assertThat(snapshots(backend)).isZero();
      assertThatExceptionOfType(WorkspaceException.class)
          .isThrownBy(() -> service.get(project, false))
          .returns(WorkspaceException.Reason.PROJECT_NOT_FOUND, WorkspaceException::reason);
    }
  }

  @Test
  void theLatestAnalysisComesWithTheMap() throws IOException {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      UUID project = register(backend);
      AnalysisReportInfo report =
          backend
              .bean(AnalysisService.class)
              .analyze(project, null, null)
              .result()
              .orTimeout(30, TimeUnit.SECONDS)
              .join();

      assertThat(backend.bean(ArchitectureService.class).get(project, false).analysis())
          .contains(report);
    }
  }
}
