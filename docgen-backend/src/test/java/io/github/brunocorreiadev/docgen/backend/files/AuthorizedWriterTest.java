package io.github.brunocorreiadev.docgen.backend.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException.Problem;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Every write to a user's directory goes through these checks (EP05-T07). */
class AuthorizedWriterTest {

  @TempDir Path temp;

  private Path root;
  private ProjectInfo writable;
  private AuthorizedWriter writer;
  private Path data;

  @BeforeEach
  void setUp() throws IOException {
    root = Files.createDirectories(temp.resolve("repo")).toRealPath();
    writable = project(true);
    data = temp.resolve("data");
    writer = new AuthorizedWriter(DataDirectory.ensureCreated(data));
  }

  private ProjectInfo project(boolean writeAllowed) {
    return new ProjectInfo(
        UUID.randomUUID(), "repo", root, writeAllowed, Instant.EPOCH, Instant.EPOCH);
  }

  private static Problem problemOf(Runnable action) {
    try {
      action.run();
    } catch (WriteRefusedException e) {
      return e.problem();
    }
    throw new AssertionError("write was not refused");
  }

  @Test
  void reportsEachWriteAfterItIsOnDiskAndNothingForARefusal() throws IOException {
    java.util.List<Object> published = new java.util.ArrayList<>();
    Path exports = Files.createDirectories(temp.resolve("exports")).toRealPath();
    Files.createDirectories(root.resolve("docs"));
    AuthorizedWriter reporting =
        new AuthorizedWriter(
            DataDirectory.ensureCreated(data), java.util.List.of(), published::add);

    reporting.writeToRepository(writable, "docs\\guide.md", "ção\n", null, true);
    reporting.export(exports, "guide.md", "x", null, true);
    problemOf(() -> reporting.writeToRepository(writable, "docs/guide.md", "y", null, true));

    assertThat(published)
        .containsExactly(
            new FileWritten(
                FileWritten.Kind.REPOSITORY,
                writable.id(),
                null,
                "docs/guide.md",
                AuthorizedWriter.sha256("ção\n"),
                6),
            new FileWritten(
                FileWritten.Kind.EXPORT,
                null,
                null,
                exports.resolve("guide.md").toString(),
                AuthorizedWriter.sha256("x"),
                1));
  }

  @Test
  void anApprovedChangeCreatesItsFoldersAndIsReportedWithItsTask() throws IOException {
    java.util.List<Object> published = new java.util.ArrayList<>();
    AuthorizedWriter reporting =
        new AuthorizedWriter(
            DataDirectory.ensureCreated(data), java.util.List.of(), published::add);
    UUID task = UUID.randomUUID();

    String hash =
        reporting.writeChange(writable, task, "a/b/C.java", "x", null, null, true).sha256();
    reporting.deleteFromRepository(writable, task, "a/b/C.java", hash, true);

    assertThat(root.resolve("a/b")).isEmptyDirectory();
    assertThat(published)
        .containsExactly(
            new FileWritten(
                FileWritten.Kind.REPOSITORY, writable.id(), task, "a/b/C.java", hash, 1),
            new FileWritten(
                FileWritten.Kind.REPOSITORY_DELETION, writable.id(), task, "a/b/C.java", hash, 0));
  }

  @Test
  void aDeletionNeedsApprovalPermissionTheSameContentAndARegularFile() throws IOException {
    Files.writeString(root.resolve("a.txt"), "a");
    Files.createDirectories(root.resolve("folder"));
    String hash = AuthorizedWriter.sha256("a");
    UUID task = UUID.randomUUID();

    assertThat(problemOf(() -> delete(writable, task, "a.txt", hash, false)))
        .isEqualTo(Problem.NOT_CONFIRMED);
    assertThat(problemOf(() -> delete(project(false), task, "a.txt", hash, true)))
        .isEqualTo(Problem.WRITE_NOT_ALLOWED);
    assertThat(problemOf(() -> delete(writable, task, "a.txt", AuthorizedWriter.sha256("b"), true)))
        .isEqualTo(Problem.CONFLICT);
    assertThat(problemOf(() -> delete(writable, task, "gone.txt", hash, true)))
        .isEqualTo(Problem.CONFLICT);
    assertThat(problemOf(() -> delete(writable, task, "folder", hash, true)))
        .isEqualTo(Problem.NOT_A_FILE);
    assertThat(problemOf(() -> delete(writable, task, "../a.txt", hash, true)))
        .isEqualTo(Problem.OUTSIDE_ROOT);
    assertThat(root.resolve("a.txt")).hasContent("a");
  }

  private void delete(ProjectInfo project, UUID task, String path, String hash, boolean approved) {
    writer.deleteFromRepository(project, task, path, hash, approved);
  }

  @Test
  void aNewFileMayNotGoUnderAFileOrALink() throws IOException {
    Files.writeString(root.resolve("file"), "x");
    writer.requirePlace(root, "new/deep/A.java");
    assertThat(problemOf(() -> writer.requirePlace(root, "file/A.java")))
        .isEqualTo(Problem.NO_PARENT_DIRECTORY);

    Path outside = Files.createDirectories(temp.resolve("outside"));
    try {
      Files.createSymbolicLink(root.resolve("link"), outside);
    } catch (IOException | UnsupportedOperationException e) {
      assumeThat(false).as("links are not available here").isTrue();
    }
    assertThat(problemOf(() -> writer.requirePlace(root, "link/A.java")))
        .isEqualTo(Problem.SYMBOLIC_LINK);
    assertThat(
            problemOf(() ->
                writer.writeChange(
                    writable, UUID.randomUUID(), "link/sub/A.java", "x", null, null, true)))
        .isEqualTo(Problem.SYMBOLIC_LINK);
    assertThat(outside).isEmptyDirectory();
  }

  @Test
  void aFileKeepsItsPermissionsAndANewOneGetsTheUsualOnes() throws IOException {
    assumeThat(Files.getFileStore(root).supportsFileAttributeView("posix")).isTrue();
    Path script = Files.writeString(root.resolve("run.sh"), "old");
    var executable = java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-x--x");
    Files.setPosixFilePermissions(script, executable);
    var usual = Files.getPosixFilePermissions(Files.createFile(root.resolve("usual")));
    UUID task = UUID.randomUUID();

    writer.writeToRepository(writable, "run.sh", "new", AuthorizedWriter.sha256("old"), true);
    writer.writeToRepository(writable, "new.txt", "x", null, true);
    assertThat(Files.getPosixFilePermissions(script)).isEqualTo(executable);
    assertThat(Files.getPosixFilePermissions(root.resolve("new.txt"))).isEqualTo(usual);

    // Deleted and put back, as when a change set is undone halfway.
    var kept =
        writer.deleteFromRepository(writable, task, "run.sh", AuthorizedWriter.sha256("new"), true);
    writer.writeChange(writable, task, "run.sh", "new", null, kept, true);
    assertThat(Files.getPosixFilePermissions(script)).isEqualTo(executable);
  }

  @Test
  void aPathThatArrivesAsDataIsCheckedWithoutTheDisk() {
    assertThat(AuthorizedWriter.isValidRelativePath("src/main/App.java")).isTrue();
    assertThat(AuthorizedWriter.isValidRelativePath("src\\main\\App.java")).isTrue();
    for (String bad :
        new String[] {
          null,
          "",
          " ",
          "/etc/passwd",
          "\\\\server\\share",
          "C:\\x",
          "c:x",
          "../a",
          "a/../b",
          "a/./b",
          "a//b",
          "a/",
          "CON",
          "a/nul.txt",
          "a\u0000b",
          "a\u202eb",
          "x".repeat(1001)
        }) {
      assertThat(AuthorizedWriter.isValidRelativePath(bad)).as(String.valueOf(bad)).isFalse();
    }
  }

  @Test
  void createsANewFileOnlyWhenItMustNotExist() throws IOException {
    AuthorizedWriter.WriteResult result =
        writer.writeToRepository(writable, "README.md", "# New\n", null, true);

    assertThat(Files.readString(root.resolve("README.md"))).isEqualTo("# New\n");
    assertThat(result.sha256()).isEqualTo(AuthorizedWriter.sha256("# New\n"));
    assertThat(problemOf(() -> writer.writeToRepository(writable, "README.md", "x", null, true)))
        .isEqualTo(Problem.CONFLICT);
  }

  @Test
  void replacesAFileWithTheReviewedHashAndLeavesNoPlainCopyBehind() throws IOException {
    Files.writeString(root.resolve("README.md"), "old");
    String reviewed = writer.currentHash(root, "README.md").orElseThrow();

    AuthorizedWriter.WriteResult result =
        writer.writeToRepository(writable, "README.md", "new", reviewed, true);

    assertThat(Files.readString(root.resolve("README.md"))).isEqualTo("new");
    assertThat(result.sha256()).isEqualTo(AuthorizedWriter.sha256("new"));
    try (Stream<Path> leftovers = Files.list(root)) {
      assertThat(leftovers.map(p -> p.getFileName().toString())).containsExactly("README.md");
    }
    // ADR 0010: the replaced file is kept as a version in the encrypted database, never as a
    // plain-text copy in the data folder.
    assertThat(data.resolve("backups")).doesNotExist();
  }

  @Test
  void refusesWhenTheFileChangedSinceTheReview() throws IOException {
    Files.writeString(root.resolve("README.md"), "reviewed");
    String reviewed = writer.currentHash(root, "README.md").orElseThrow();
    Files.writeString(root.resolve("README.md"), "edited by the user meanwhile");

    assertThat(
            problemOf(() -> writer.writeToRepository(writable, "README.md", "new", reviewed, true)))
        .isEqualTo(Problem.CONFLICT);
    assertThat(Files.readString(root.resolve("README.md")))
        .isEqualTo("edited by the user meanwhile");
  }

  @Test
  void refusesWithoutConfirmationOrPermission() {
    assertThat(problemOf(() -> writer.writeToRepository(writable, "README.md", "x", null, false)))
        .isEqualTo(Problem.NOT_CONFIRMED);
    assertThat(
            problemOf(() -> writer.writeToRepository(project(false), "README.md", "x", null, true)))
        .isEqualTo(Problem.WRITE_NOT_ALLOWED);
    assertThat(root.resolve("README.md")).doesNotExist();
  }

  @Test
  void refusesTargetsOutsideTheRoot() {
    for (String path :
        new String[] {
          "../escape.md", "a/../../escape.md", "/etc/passwd", "C:/x.md", "", "a//b.md", "./x.md"
        }) {
      assertThat(problemOf(() -> writer.writeToRepository(writable, path, "x", null, true)))
          .as(path)
          .isEqualTo(Problem.OUTSIDE_ROOT);
    }
    assertThat(temp.resolve("escape.md")).doesNotExist();
  }

  @Test
  void refusesNamesThatAreInvalidOrMisleading() {
    for (String path :
        new String[] {
          "a\u0000.md",
          "line\nbreak.md",
          "invoice\u202Etxt.md",
          "zero\u200Bwidth.md",
          "dir/CON",
          "nul.md",
          "Com1.txt",
          "LPT9",
          "trailing.",
          "trailing ",
          "dir/a:b.md",
          "q?.md"
        }) {
      assertThat(problemOf(() -> writer.writeToRepository(writable, path, "x", null, true)))
          .as(path)
          .isEqualTo(Problem.INVALID_NAME);
    }
    assertThat(AuthorizedWriter.validName("README.md")).isTrue();
    assertThat(AuthorizedWriter.validName("configuração.md")).isTrue();
    assertThat(AuthorizedWriter.validName("console.md")).isTrue();
    assertThat(AuthorizedWriter.validName("COM10")).isTrue();
  }

  @Test
  void refusesALinkOnTheWay() throws IOException {
    Path outside = Files.createDirectories(temp.resolve("outside"));
    try {
      Files.createSymbolicLink(root.resolve("docs"), outside);
      Files.createSymbolicLink(root.resolve("LINK.md"), outside.resolve("target.md"));
    } catch (UnsupportedOperationException | IOException e) {
      assumeThat(false).as("symbolic links not available: " + e).isTrue();
    }

    assertThat(
            problemOf(() -> writer.writeToRepository(writable, "docs/README.md", "x", null, true)))
        .isEqualTo(Problem.SYMBOLIC_LINK);
    assertThat(problemOf(() -> writer.writeToRepository(writable, "LINK.md", "x", null, true)))
        .isEqualTo(Problem.SYMBOLIC_LINK);
    assertThat(outside.resolve("README.md")).doesNotExist();
  }

  @Test
  void writesVaultNotesOnlyInsideTheNamespaceCreatingFoldersOneByOne() throws IOException {
    java.util.List<Object> published = new java.util.ArrayList<>();
    AuthorizedWriter reporting =
        new AuthorizedWriter(
            DataDirectory.ensureCreated(data), java.util.List.of(), published::add);
    Path namespace = Files.createDirectories(temp.resolve("vault/DocGen")).toRealPath();

    AuthorizedWriter.WriteResult first =
        reporting.writeToVault(namespace, "Projects/billing/Decisions/Use JWT.md", "v1", null);
    Path file = namespace.resolve("Projects/billing/Decisions/Use JWT.md");

    assertThat(file).hasContent("v1");
    assertThat(published)
        .containsExactly(FileWritten.toVault(file, AuthorizedWriter.sha256("v1"), 2));
    assertThat(
            problemOf(() ->
                reporting.writeToVault(
                    namespace, "Projects/billing/Decisions/Use JWT.md", "v2", null)))
        .as("a new note never replaces a file")
        .isEqualTo(Problem.CONFLICT);
    reporting.writeToVault(
        namespace, "Projects/billing/Decisions/Use JWT.md", "v2", first.sha256());
    assertThat(file).hasContent("v2");
    assertThat(problemOf(() -> reporting.writeToVault(namespace, "../escape.md", "x", null)))
        .isEqualTo(Problem.OUTSIDE_ROOT);
    assertThat(problemOf(() -> reporting.writeToVault(Path.of("DocGen"), "a.md", "x", null)))
        .isEqualTo(Problem.NO_PARENT_DIRECTORY);
    assertThat(temp.resolve("vault/escape.md")).doesNotExist();
  }

  @Test
  void neverWritesAVaultNoteThroughALink() throws IOException {
    Path vault = Files.createDirectories(temp.resolve("vault")).toRealPath();
    Path namespace = Files.createDirectories(vault.resolve("DocGen"));
    Path outside = Files.createDirectories(temp.resolve("outside"));
    try {
      Files.createSymbolicLink(namespace.resolve("Global"), outside);
      Files.createSymbolicLink(vault.resolve("Linked"), namespace);
    } catch (UnsupportedOperationException | IOException e) {
      assumeThat(false).as("symbolic links not available: " + e).isTrue();
    }

    assertThat(problemOf(() -> writer.writeToVault(namespace, "Global/a.md", "x", null)))
        .isEqualTo(Problem.SYMBOLIC_LINK);
    assertThat(problemOf(() -> writer.writeToVault(namespace, "Global/new/a.md", "x", null)))
        .isEqualTo(Problem.SYMBOLIC_LINK);
    assertThat(problemOf(() -> writer.writeToVault(vault.resolve("Linked"), "a.md", "x", null)))
        .as("the namespace itself is a link")
        .isEqualTo(Problem.NO_PARENT_DIRECTORY);
    try (Stream<Path> files = Files.list(outside)) {
      assertThat(files).isEmpty();
    }
  }

  @Test
  void refusesAMissingDirectoryAndADirectoryAsTarget() throws IOException {
    Files.createDirectories(root.resolve("folder"));

    assertThat(
            problemOf(
                () -> writer.writeToRepository(writable, "missing/README.md", "x", null, true)))
        .isEqualTo(Problem.NO_PARENT_DIRECTORY);
    assertThat(problemOf(() -> writer.writeToRepository(writable, "folder", "x", "abc", true)))
        .isEqualTo(Problem.NOT_A_FILE);
  }

  @Test
  void exportsIntoAChosenDirectoryButNotIntoTheDataFolder() throws IOException {
    Path exports = Files.createDirectories(temp.resolve("exports"));

    writer.export(exports, "README.md", "# Exported", null, true);
    String exported = writer.currentHash(exports.toRealPath(), "README.md").orElseThrow();
    writer.export(exports, "README.md", "# Again", exported, true);

    assertThat(Files.readString(exports.resolve("README.md"))).isEqualTo("# Again");
    assertThat(data.resolve("backups")).doesNotExist();
    assertThatThrownBy(() -> writer.export(temp.resolve("data"), "README.md", "x", null, true))
        .isInstanceOf(WriteRefusedException.class);
    assertThatThrownBy(() -> writer.export(Path.of("relative"), "README.md", "x", null, true))
        .isInstanceOf(WriteRefusedException.class);
    assertThat(problemOf(() -> writer.export(exports, "../x.md", "x", null, true)))
        .isEqualTo(Problem.OUTSIDE_ROOT);
  }

  @Test
  void exportsThroughALinkButNeverIntoASystemFolder() throws IOException {
    Path secrets = Files.createDirectories(temp.resolve("home/.ssh"));
    Path documents = Files.createDirectories(temp.resolve("elsewhere/documents"));
    AuthorizedWriter guarded =
        new AuthorizedWriter(
            DataDirectory.ensureCreated(data),
            java.util.List.of(temp.resolve("home/.ssh")),
            event -> {});
    Path linkToDocuments = temp.resolve("documents-link");
    Path linkToSecrets = temp.resolve("secrets-link");
    try {
      Files.createSymbolicLink(linkToDocuments, documents);
      Files.createSymbolicLink(linkToSecrets, secrets);
    } catch (UnsupportedOperationException | IOException e) {
      assumeThat(false).as("symbolic links not available: " + e).isTrue();
    }

    guarded.export(linkToDocuments, "README.md", "# Exported", null, true);

    assertThat(Files.readString(documents.resolve("README.md"))).isEqualTo("# Exported");
    assertThat(problemOf(() -> guarded.export(secrets, "README.md", "x", null, true)))
        .isEqualTo(Problem.INVALID_EXPORT_DIRECTORY);
    assertThat(problemOf(() -> guarded.export(linkToSecrets, "README.md", "x", null, true)))
        .isEqualTo(Problem.INVALID_EXPORT_DIRECTORY);
    assertThat(secrets.resolve("README.md")).doesNotExist();
  }
}
