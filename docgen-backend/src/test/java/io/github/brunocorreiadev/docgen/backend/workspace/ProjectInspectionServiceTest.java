package io.github.brunocorreiadev.docgen.backend.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInspection.ExtensionCount;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.FileSystemUtils;

class ProjectInspectionServiceTest {

  @TempDir Path temp;

  private BackendContext backend;
  private ProjectInspectionService inspections;
  private ProjectService projects;
  private Path repository;

  @BeforeEach
  void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    inspections = backend.bean(ProjectInspectionService.class);
    projects = backend.bean(ProjectService.class);
    repository = Files.createDirectories(temp.resolve("repos/app"));
    write("README.md", "# app\n");
    write("src/App.java", "class App {}\n");
    write("src/Util.java", "class Util {}\n");
    write(".env", "TOKEN=abc\n");
    write(".git/config", "[core]\n");
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  private void write(String relative, String content) throws IOException {
    Path file = repository.resolve(relative);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  @Test
  void countsWhatTheGuardianLetsDocGenRead() {
    ProjectInfo project = projects.create("app", repository.toString());

    ProjectInspection inspection = inspections.inspect(project.id());

    assertThat(inspection.projectId()).isEqualTo(project.id());
    assertThat(inspection.repositoryStatus()).isEqualTo(RepositoryStatus.AVAILABLE);
    assertThat(inspection.includedFiles()).isEqualTo(3);
    assertThat(inspection.includedBytes()).isEqualTo(6 + 13 + 14);
    assertThat(inspection.truncated()).isFalse();
    assertThat(inspection.extensions())
        .containsExactly(new ExtensionCount("java", 2), new ExtensionCount("md", 1));
    // The credentials file and the .git directory are left out, and said so.
    assertThat(inspection.excluded().byReason())
        .containsEntry(ExclusionReason.SENSITIVE_FILE, 1)
        .containsEntry(ExclusionReason.DEFAULT_DIRECTORY, 1);
    assertThat(inspection.excluded().total()).isEqualTo(2);
    assertThat(inspection.inspectedAt()).isNotNull();
  }

  @Test
  void aMissingRepositoryIsReportedWithoutCounting() throws IOException {
    ProjectInfo project = projects.create("app", repository.toString());
    FileSystemUtils.deleteRecursively(repository);

    ProjectInspection inspection = inspections.inspect(project.id());

    assertThat(inspection.repositoryStatus()).isEqualTo(RepositoryStatus.MISSING);
    assertThat(inspection.includedFiles()).isZero();
    assertThat(inspection.extensions()).isEmpty();
    assertThat(inspection.excluded().byReason()).isEmpty();
  }

  @Test
  void anUnknownProjectIsNotFound() {
    assertThatThrownBy(() -> inspections.inspect(UUID.randomUUID()))
        .isInstanceOfSatisfying(
            WorkspaceException.class,
            e -> assertThat(e.reason()).isEqualTo(WorkspaceException.Reason.PROJECT_NOT_FOUND));
  }

  @Test
  void extensionsAreLowerCaseAndDotFilesHaveNone() {
    assertThat(ProjectInspectionService.extensionOf("src/Main.JAVA")).isEqualTo("java");
    assertThat(ProjectInspectionService.extensionOf("archive.tar.gz")).isEqualTo("gz");
    assertThat(ProjectInspectionService.extensionOf("Makefile")).isEmpty();
    assertThat(ProjectInspectionService.extensionOf("conf/.editorconfig")).isEmpty();
    assertThat(ProjectInspectionService.extensionOf("dir.d/file.")).isEmpty();
  }

  @Test
  void extensionsAreMostFrequentFirstStableAndCapped() {
    List<InventoryEntry> files =
        new ArrayList<>(
            IntStream.range(0, 30)
                .mapToObj(i -> new InventoryEntry("f" + i + ".e" + i, 1, 0))
                .toList());
    files.add(new InventoryEntry("x.e7", 1, 0));

    List<ExtensionCount> extensions = ProjectInspectionService.extensions(files);

    assertThat(extensions).hasSize(ProjectInspectionService.MAX_EXTENSIONS);
    assertThat(extensions.getFirst()).isEqualTo(new ExtensionCount("e7", 2));
    // Equal counts are ordered by name, so two runs print the same list.
    assertThat(extensions.get(1)).isEqualTo(new ExtensionCount("e0", 1));
    assertThat(extensions.get(2)).isEqualTo(new ExtensionCount("e1", 1));
  }
}
