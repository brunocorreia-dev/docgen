package io.github.brunocorreiadev.docgen.backend.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException.Reason;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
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
  void withoutANameTheProjectIsNamedAfterItsDirectory() throws IOException {
    assertThat(projects.create(null, repository.toString()).name()).isEqualTo("app");
  }

  @Test
  void theDefaultNameComesFromTheRealPathNotFromALink() throws IOException {
    Path link = temp.resolve("repos/shortcut");
    try {
      Files.createSymbolicLink(link, repository);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "symbolic links are not available here: " + e);
    }

    assertThat(projects.create(null, link.toString()).name()).isEqualTo("app");
  }

  @Test
  void aChosenNameIsCheckedBeforeThePath() {
    // An invalid name must not make DocGen resolve a path it will not use.
    assertReason(() -> projects.create(" ", "relative/path"), Reason.INVALID_NAME);
  }

  @Test
  void pagesByNameIgnoringCaseWithAStableCursor() throws IOException {
    for (String name : List.of("beta", "Alpha", "delta", "alpha", "Gamma")) {
      register(name);
    }
    ProjectQuery query = ProjectQuery.firstPage().withLimit(2);

    ProjectPage first = projects.page(query);
    // Registered after the first page was read, and ordered before its cursor: must not shift the
    // next page.
    register("aardvark");
    List<String> rest = names(query.after(first.nextCursor()));

    assertThat(first.items()).extracting(ProjectInfo::name).containsExactly("Alpha", "alpha");
    assertThat(rest).containsExactly("beta", "delta", "Gamma");
    assertThat(names(query.withOrder(ProjectQuery.Sort.NAME, true)))
        .containsExactly("Gamma", "delta", "beta", "alpha", "Alpha", "aardvark");
  }

  @Test
  void filtersByNameIgnoringCase() throws IOException {
    for (String name : List.of("Alpha", "beta", "Gamma", "alphabet")) {
      register(name);
    }

    assertThat(names(ProjectQuery.firstPage().withNameContaining("ALPH")))
        .containsExactly("Alpha", "alphabet");
    assertThat(names(ProjectQuery.firstPage().withNameContaining("zz"))).isEmpty();
  }

  @Test
  void pagesByCreationAndUpdateTimeOneProjectAtATime() throws IOException {
    for (String name : List.of("one", "two", "three")) {
      register(name);
    }
    UUID touched = projects.list().getFirst().id();
    projects.rename(touched, "renamed");

    ProjectQuery byCreation = ProjectQuery.firstPage().withLimit(1);
    byCreation = byCreation.withOrder(ProjectQuery.Sort.CREATED_AT, false);
    ProjectQuery byUpdate = byCreation.withOrder(ProjectQuery.Sort.UPDATED_AT, true);

    assertThat(names(byCreation)).hasSize(3).doesNotHaveDuplicates();
    assertThat(names(byUpdate).getFirst()).isEqualTo("renamed");
  }

  @Test
  void aNameWithTheSeparatorOrManyBytesStillMakesAValidCursor() throws IOException {
    register("a|b");
    // 100 characters, 298 bytes in UTF-8; the 'm' keeps it between the other two names.
    register("m" + "\u8a9e".repeat(ProjectService.MAX_NAME_LENGTH - 1));
    register("z");
    ProjectQuery query = ProjectQuery.firstPage().withLimit(1);

    String afterPipe = projects.page(query).nextCursor();
    String afterLongName = projects.page(query.after(afterPipe)).nextCursor();

    assertThat(afterLongName.length()).isLessThanOrEqualTo(ProjectCursor.MAX_LENGTH);
    assertThat(projects.page(query.after(afterLongName)).items())
        .extracting(ProjectInfo::name)
        .containsExactly("z");
  }

  @Test
  void refusesABadCursorLimitOrFilter() throws IOException {
    register("one");
    register("two");
    String byName = projects.page(ProjectQuery.firstPage().withLimit(1)).nextCursor();
    ProjectQuery byCreation =
        ProjectQuery.firstPage().withOrder(ProjectQuery.Sort.CREATED_AT, false);

    assertReason(() -> projects.page(byCreation.after(byName)), Reason.INVALID_QUERY);
    assertReason(() -> projects.page(byCreation.after("not a cursor")), Reason.INVALID_QUERY);
    assertReason(
        () -> projects.page(byCreation.after("a".repeat(ProjectCursor.MAX_LENGTH + 1))),
        Reason.INVALID_QUERY);
    assertReason(() -> ProjectQuery.firstPage().withLimit(0), Reason.INVALID_QUERY);
    assertReason(
        () -> ProjectQuery.firstPage().withLimit(ProjectQuery.MAX_LIMIT + 1), Reason.INVALID_QUERY);
    assertReason(
        () -> ProjectQuery.firstPage().withNameContaining("x".repeat(101)), Reason.INVALID_QUERY);
  }

  @Test
  void updatesTheNameAndTheWritePermissionTogetherOrOneAtATime() {
    UUID id = projects.create("app", repository.toString()).id();

    ProjectInfo both = projects.update(id, "Application", true);
    ProjectInfo onlyWrite = projects.update(id, null, false);

    assertThat(both.name()).isEqualTo("Application");
    assertThat(both.repositoryWriteAllowed()).isTrue();
    assertThat(onlyWrite.name()).isEqualTo("Application");
    assertThat(onlyWrite.repositoryWriteAllowed()).isFalse();
    assertReason(() -> projects.update(id, "", true), Reason.INVALID_NAME);
    assertThat(projects.open(id).project().repositoryWriteAllowed()).isFalse();
    assertReason(() -> projects.update(UUID.randomUUID(), "x", null), Reason.PROJECT_NOT_FOUND);
  }

  @Test
  void aProjectWithATaskThatIsNotOverCannotBeRemoved() {
    UUID id = projects.create("app", repository.toString()).id();
    TaskService tasks = backend.bean(TaskService.class);
    TaskInfo task = tasks.create(id, "Add a health check");

    assertReason(() -> projects.remove(id), Reason.PROJECT_HAS_ACTIVE_TASKS);
    assertThat(projects.list()).hasSize(1);

    assertThat(tasks.cancel(task.id()).state().isFinal()).isTrue();
    projects.remove(id);

    assertThat(projects.list()).isEmpty();
    JdbcTemplate jdbc = backend.bean(JdbcTemplate.class);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM task", Integer.class)).isZero();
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

  private void register(String name) throws IOException {
    Path directory = Files.createDirectories(temp.resolve("repos/r" + projects.count()));
    projects.create(name, directory.toString());
  }

  /** Names of every project the query reaches, following the cursors. */
  private List<String> names(ProjectQuery query) {
    List<String> names = new ArrayList<>();
    ProjectPage page = projects.page(query);
    page.items().forEach(p -> names.add(p.name()));
    while (page.nextCursor() != null) {
      page = projects.page(query.after(page.nextCursor()));
      page.items().forEach(p -> names.add(p.name()));
    }
    return names;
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
