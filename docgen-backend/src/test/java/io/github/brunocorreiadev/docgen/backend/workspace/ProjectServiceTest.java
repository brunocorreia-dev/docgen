package io.github.brunocorreiadev.docgen.backend.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException.Reason;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

class ProjectServiceTest {

  @TempDir Path temp;

  private BackendContext backend;
  private ProjectService projects;
  private Path repository;

  @BeforeEach
  void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    projects = backend.bean(ProjectService.class);
    repository = Files.createDirectories(temp.resolve("repos/app"));
    Files.writeString(repository.resolve("README.md"), "# app\n");
    Files.createDirectories(repository.resolve("src/main"));
    Files.writeString(repository.resolve("src/main/App.java"), "class App {}\n");
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  @Test
  void createsAProjectWithTheRealPathAndWriteAccessOff() throws IOException {
    ProjectInfo created = projects.create("  My app  ", repository.toString());

    assertThat(created.name()).isEqualTo("My app");
    assertThat(created.repositoryPath()).isEqualTo(repository.toRealPath());
    assertThat(created.repositoryWriteAllowed()).isFalse();
    assertThat(created.createdAt()).isEqualTo(created.updatedAt());
    assertThat(projects.list()).containsExactly(created);
  }

  @Test
  void refusesInvalidNamesAndPaths() {
    assertReason(() -> projects.create(" ", repository.toString()), Reason.INVALID_NAME);
    assertReason(
        () -> projects.create("a".repeat(101), repository.toString()), Reason.INVALID_NAME);
    assertReason(() -> projects.create("bad\nname", repository.toString()), Reason.INVALID_NAME);
    assertThatThrownBy(() -> projects.create("app", "relative/path"))
        .isInstanceOf(RepositoryPathException.class);
    assertThat(projects.list()).isEmpty();
  }

  @Test
  void aRepositoryIsRegisteredOnlyOnceEvenThroughAnotherPath() throws IOException {
    projects.create("app", repository.toString());
    Path sameDirectory = temp.resolve("repos/./app");

    assertReason(
        () -> projects.create("again", sameDirectory.toString()),
        Reason.REPOSITORY_ALREADY_REGISTERED);
  }

  @Test
  void listsByName() throws IOException {
    Path other = Files.createDirectories(temp.resolve("repos/other"));
    projects.create("zeta", repository.toString());
    projects.create("alpha", other.toString());

    assertThat(projects.list()).extracting(ProjectInfo::name).containsExactly("alpha", "zeta");
  }

  @Test
  void openReportsWhetherTheRepositoryIsStillThere() throws IOException {
    Path disposable = Files.createDirectories(temp.resolve("repos/disposable"));
    UUID id = projects.create("disposable", disposable.toString()).id();
    assertThat(projects.open(id).repositoryStatus()).isEqualTo(RepositoryStatus.AVAILABLE);

    Files.delete(disposable);

    assertThat(projects.open(id).repositoryStatus()).isEqualTo(RepositoryStatus.MISSING);
    assertReason(() -> projects.open(UUID.randomUUID()), Reason.PROJECT_NOT_FOUND);
  }

  @Test
  void renamesAndConfiguresWriteAccess() {
    UUID id = projects.create("app", repository.toString()).id();

    ProjectInfo renamed = projects.rename(id, "Application");
    ProjectInfo writable = projects.setRepositoryWriteAllowed(id, true);

    assertThat(renamed.name()).isEqualTo("Application");
    assertThat(writable.repositoryWriteAllowed()).isTrue();
    assertThat(projects.open(id).project()).isEqualTo(writable);
    assertReason(() -> projects.rename(id, ""), Reason.INVALID_NAME);
  }

  @Test
  void removingAProjectDeletesItsRecordsButNeverTouchesTheRepository() throws Exception {
    UUID id = projects.create("app", repository.toString()).id();
    backend.bean(SettingsService.class).set(id, Settings.FILES_EXCLUDE_PATTERNS, "*.log");
    OperationService operations = backend.bean(OperationService.class);
    operations.create(id, "CODE_ANALYSIS", null, null);
    Map<String, String> before = snapshot(repository);

    projects.remove(id);

    assertThat(snapshot(repository)).isEqualTo(before);
    assertThat(projects.list()).isEmpty();
    JdbcTemplate jdbc = backend.bean(JdbcTemplate.class);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM project_setting", Integer.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM operation", Integer.class)).isZero();
    assertReason(() -> projects.remove(id), Reason.PROJECT_NOT_FOUND);
  }

  @Test
  void projectsSurviveARestart() throws IOException {
    ProjectInfo created = projects.create("app", repository.toString());
    backend.close();

    backend = BackendContext.start(temp.resolve("data"));

    assertThat(backend.bean(ProjectService.class).list()).containsExactly(created);
  }

  private static void assertReason(Runnable action, Reason reason) {
    assertThatThrownBy(action::run)
        .isInstanceOf(WorkspaceException.class)
        .extracting(e -> ((WorkspaceException) e).reason())
        .isEqualTo(reason);
  }

  /** Path, type, size, modification time and content hash of everything under {@code root}. */
  private static Map<String, String> snapshot(Path root) throws IOException {
    Map<String, String> entries = new TreeMap<>();
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path path : paths.toList()) {
        BasicFileAttributes attributes =
            Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        String content = attributes.isRegularFile() ? sha256(Files.readAllBytes(path)) : "-";
        entries.put(
            root.relativize(path).toString(),
            attributes.isDirectory()
                + "|"
                + attributes.size()
                + "|"
                + attributes.lastModifiedTime()
                + "|"
                + content);
      }
    }
    return entries;
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
