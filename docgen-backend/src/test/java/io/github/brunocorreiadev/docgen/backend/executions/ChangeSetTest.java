package io.github.brunocorreiadev.docgen.backend.executions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow.Begun;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * From what a model proposes to what is on disk: every way a proposal can be wrong or hostile, and
 * the all-or-nothing write (D-48; T-43, T-44, T-49, T-50).
 */
class ChangeSetTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static ChangePreparer preparer;
  private static ChangeApplier applier;

  private Path root;
  private ProjectInfo project;
  private final UUID task = UUID.randomUUID();

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    preparer = backend.bean(ChangePreparer.class);
    applier = backend.bean(ChangeApplier.class);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @BeforeEach
  void repository() throws IOException {
    root = Files.createTempDirectory(temp, "repo").toRealPath();
    ProjectService projects = backend.bean(ProjectService.class);
    UUID id = projects.create(root.getFileName().toString(), root.toString()).id();
    project = projects.setRepositoryWriteAllowed(id, true);
  }

  // --- what the user gets to see -----------------------------------------------------------------

  @Test
  void aGoodProposalBecomesTextsHashesAndWarnings() throws IOException {
    write("src/App.java", "class App {\n  int a;\n}\n");
    write("pom.xml", "<project/>\n");

    PreparedChanges prepared =
        prepare(
            List.of("src/App.java"),
            modify("./src/App.java", "int a;", "int b;"),
            create("db/migration/V2__x.sql", "SELECT 1;\n"),
            modify("pom.xml", "<project/>", "<project></project>"));

    assertThat(prepared.files())
        .extracting(FileChange::path)
        .containsExactly("src/App.java", "db/migration/V2__x.sql", "pom.xml");
    assertThat(prepared.files().getFirst().after()).isEqualTo("class App {\n  int b;\n}\n");
    assertThat(prepared.warnings())
        .hasSize(3)
        .anyMatch(w -> w.contains("step you approved: db/migration/V2__x.sql, pom.xml"))
        .anyMatch(w -> w.contains("built") && w.endsWith("pom.xml"))
        .anyMatch(w -> w.contains("migration") && w.endsWith("V2__x.sql"));
    assertThat(root.resolve("db")).as("nothing is written yet").doesNotExist();
  }

  @Test
  void editsKeepTheByteOrderMarkAndTheLineEndings() throws IOException {
    write("a.txt", "\uFEFFone\r\ntwo\r\nthree\r\n");
    FileChange change =
        prepare(List.of("a.txt"), modify("a.txt", "one\ntwo", "one\n1.5\ntwo")).files().getFirst();
    assertThat(change.after()).isEqualTo("\uFEFFone\r\n1.5\r\ntwo\r\nthree\r\n");

    write("mixed.txt", "one\r\ntwo\n");
    assertThat(prepare(List.of(), modify("mixed.txt", "two", "2")).files().getFirst().after())
        .isEqualTo("one\r\n2\n");
  }

  @Test
  void editsApplyInOrderAndEachMustMatchOnce() throws IOException {
    write("a.txt", "x = 1\ny = 1\n");
    assertThat(
            prepare(
                    List.of(),
                    file(
                        ChangeAction.MODIFY,
                        "a.txt",
                        null,
                        new ChangeDraft.Edit("x = 1", "x = 2"),
                        new ChangeDraft.Edit("x = 2\ny", "z")))
                .files()
                .getFirst()
                .after())
        .isEqualTo("z = 1\n");
    assertThat(refusal(modify("a.txt", "= 1", "= 2"))).contains("more than once");
    assertThat(refusal(modify("a.txt", "w = 1", "= 2"))).contains("does not have");
    assertThat(refusal(modify("a.txt", "x = 1", "x = 1"))).contains("would stay as it is");
    assertThat(refusal(file(ChangeAction.MODIFY, "a.txt", null))).contains("at least one edit");
  }

  // --- T-43: files out of reach ------------------------------------------------------------------

  @Test
  void refusesPathsThatEscapeOrAreHiddenFromTheAgents() throws IOException {
    write(".gitignore", "local/\n");
    write(".env", "KEY=1\n");
    for (String path :
        List.of("../x", "/etc/passwd", "a/../../x", "C:\\x", "", "a\u202Eb", "nul.txt")) {
      assertThat(refusal(create(path, "x"))).as(path).startsWith("A path is not valid");
    }
    for (String path :
        List.of(".git/hooks/pre-commit", ".GIT/config", "local/a.txt", "node_modules/a/index.js")) {
      assertThat(refusal(create(path, "x"))).as(path).contains("ignored by the project");
    }
    assertThat(refusal(modify(".env", "KEY=1", "KEY=2"))).contains("credentials");
    assertThat(refusal(delete(".env"))).contains("credentials");
    assertThat(refusal(create("keys/id_rsa", "x"))).contains("credentials");
  }

  @Test
  void refusesLinksFoldersBinariesAndTheWrongAction() throws IOException {
    write("a.txt", "x\n");
    Files.write(root.resolve("b.bin"), new byte[] {(byte) 0xFF, (byte) 0xFE, 0});
    Files.createDirectories(root.resolve("folder"));

    assertThat(refusal(create("a.txt", "y"))).contains("already exists");
    assertThat(refusal(create("a.txt/b.txt", "y"))).contains("not a folder");
    assertThat(refusal(modify("gone.txt", "x", "y"))).contains("does not exist");
    assertThat(refusal(delete("gone.txt"))).contains("does not exist");
    assertThat(refusal(delete("b.bin"))).contains("cannot be shown");
    assertThat(refusal(delete("folder"))).contains("not a file");
    assertThat(refusal(modify("a.txt", "x", "y"), delete("A.TXT"))).contains("appears twice");
    try {
      Files.createSymbolicLink(root.resolve("link.txt"), root.resolve("a.txt"));
    } catch (IOException | UnsupportedOperationException e) {
      assumeThat(false).as("links are not available here").isTrue();
    }
    assertThat(refusal(modify("link.txt", "x", "y"))).contains("symbolic link");
  }

  // --- T-49 and T-50: a diff that lies -----------------------------------------------------------

  @Test
  void refusesToWriteTheMarkerOfARedactedSecret() throws IOException {
    write("app.properties", "name = shop\npassword = aaaa-bbbb\n");
    assertThat(refusal(modify("app.properties", "name = shop", "password = [REDACTED]")))
        .contains("stands for a secret");
    assertThat(refusal(modify("app.properties", "password = [REDACTED]", "password = x")))
        .contains("hidden secret");
    assertThat(refusal(create("b.properties", "password = [REDACTED]")))
        .contains("stands for a secret");
    // Code that really is about the marker can still be edited around it.
    write("Redactor.java", "String MARK = \"[REDACTED]\";\n");
    assertThat(
            prepare(
                    List.of(),
                    modify("Redactor.java", "MARK = \"[REDACTED]\"", "M = \"[REDACTED]\""))
                .files())
        .hasSize(1);
  }

  @Test
  void refusesCharactersTheUserWouldNotSee() throws IOException {
    write("a.txt", "x\n");
    for (String hidden :
        List.of("\u202E", "\u2066", "\u200B", "\u200D", "\uFEFF", "\u3164", "\u001B[2K", "a\rb")) {
      assertThat(refusal(modify("a.txt", "x", "y" + hidden + "z")))
          .contains("invisible character U+");
      assertThat(refusal(create("new.txt", "y" + hidden + "z"))).contains("invisible character");
    }
    // Accents, a tab and a family emoji, whose parts a zero-width joiner holds together, are fine.
    String family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";
    assertThat(prepare(List.of(), modify("a.txt", "x", "\tção " + family)).files()).hasSize(1);
  }

  // --- T-44: the write ---------------------------------------------------------------------------

  @Test
  void writesEverythingAndLeavesATrailWithTheTask() throws IOException {
    write("a.txt", "a\n");
    write("old.txt", "old\n");
    List<FileChange> changes =
        prepare(List.of(), modify("a.txt", "a", "b"), create("x/y/new.txt", "n"), delete("old.txt"))
            .files();

    assertThat(apply(project, changes, false)).isEmpty();

    assertThat(root.resolve("a.txt")).hasContent("b\n");
    assertThat(root.resolve("x/y/new.txt")).hasContent("n");
    assertThat(root.resolve("old.txt")).doesNotExist();
    assertThat(backend.bean(AuditService.class).forTask(task))
        .extracting(AuditEventInfo::action, AuditEventInfo::actor)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple("FILE_WRITTEN", Actor.AGENT),
            org.assertj.core.groups.Tuple.tuple("FILE_WRITTEN", Actor.AGENT),
            org.assertj.core.groups.Tuple.tuple("FILE_DELETED", Actor.AGENT));
    // Running it again, as after a crash that lost the record, changes nothing.
    assertThat(apply(project, changes, true)).isEmpty();
    assertThat(root.resolve("a.txt")).hasContent("b\n");
  }

  @Test
  void aFileChangedAfterTheApprovalStopsTheWholeSet() throws IOException {
    write("a.txt", "a\n");
    write("b.txt", "b\n");
    List<FileChange> changes =
        prepare(List.of(), modify("a.txt", "a", "A"), modify("b.txt", "b", "B"), create("c", "c"))
            .files();
    write("b.txt", "mine\n");

    assertThat(apply(project, changes, false)).containsExactly("b.txt");

    assertThat(root.resolve("a.txt")).hasContent("a\n");
    assertThat(root.resolve("b.txt")).hasContent("mine\n");
    assertThat(root.resolve("c")).doesNotExist();
  }

  @Test
  void aCrashHalfwayIsFinishedOrUndone() throws IOException {
    write("a.txt", "a\n");
    write("b.txt", "b\n");
    List<FileChange> changes =
        prepare(List.of(), modify("a.txt", "a", "A"), modify("b.txt", "b", "B")).files();
    write("a.txt", "A\n"); // written before the crash

    assertThat(apply(project, changes, true)).isEmpty();
    assertThat(root.resolve("b.txt")).hasContent("B\n");

    write("a.txt", "A\n");
    write("b.txt", "mine\n"); // changed by the user while DocGen was down
    assertThat(apply(project, changes, true)).containsExactly("b.txt");
    assertThat(root.resolve("a.txt")).as("put back").hasContent("a\n");
    assertThat(root.resolve("b.txt")).hasContent("mine\n");
  }

  @Test
  void aFailedWritePutsBackWhatWasWritten() throws IOException {
    assumeThat(Files.getFileStore(root).supportsFileAttributeView("posix")).isTrue();
    assumeThat(System.getProperty("user.name")).as("root ignores permissions").isNotEqualTo("root");
    write("a.txt", "a\n");
    write("closed/b.txt", "b\n");
    List<FileChange> changes =
        prepare(List.of(), modify("a.txt", "a", "A"), modify("closed/b.txt", "b", "B")).files();
    Path closed = root.resolve("closed");
    Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("r-xr-xr-x"));
    try {
      assertThatThrownBy(() -> apply(project, changes, false))
          .isInstanceOf(UncheckedIOException.class);
    } finally {
      Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("rwxr-xr-x"));
    }
    assertThat(root.resolve("a.txt")).hasContent("a\n");
  }

  @Test
  void aProjectThatForbidsWritesIsNotTouched() throws IOException {
    List<FileChange> changes = prepare(List.of(), create("a.txt", "a")).files();
    ProjectInfo closed =
        backend.bean(ProjectService.class).setRepositoryWriteAllowed(project.id(), false);

    assertThatThrownBy(() -> apply(closed, changes, false))
        .isInstanceOfSatisfying(
            WriteRefusedException.class,
            e ->
                assertThat(e.problem()).isEqualTo(WriteRefusedException.Problem.WRITE_NOT_ALLOWED));
    assertThat(root.resolve("a.txt")).doesNotExist();
  }

  private List<String> apply(ProjectInfo target, List<FileChange> changes, boolean resumed) {
    return applier.apply(target, task, new Begun(changes, Map.of(), resumed));
  }

  private PreparedChanges prepare(List<String> approved, ChangeDraft.File... files) {
    return preparer.prepare(project, approved, new ChangeDraft("what it does", List.of(files)));
  }

  private String refusal(ChangeDraft.File... files) {
    try {
      prepare(List.of(), files);
    } catch (ProposalRefusedException e) {
      return e.getMessage();
    }
    throw new AssertionError("the proposal was not refused");
  }

  private static ChangeDraft.File create(String path, String content) {
    return file(ChangeAction.CREATE, path, content);
  }

  private static ChangeDraft.File modify(String path, String find, String replace) {
    return file(ChangeAction.MODIFY, path, null, new ChangeDraft.Edit(find, replace));
  }

  private static ChangeDraft.File delete(String path) {
    return file(ChangeAction.DELETE, path, null);
  }

  private static ChangeDraft.File file(
      ChangeAction action, String path, String content, ChangeDraft.Edit... edits) {
    return new ChangeDraft.File(action, path, content, List.of(edits));
  }

  private void write(String path, String content) throws IOException {
    Path file = root.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content, StandardCharsets.UTF_8);
  }
}
