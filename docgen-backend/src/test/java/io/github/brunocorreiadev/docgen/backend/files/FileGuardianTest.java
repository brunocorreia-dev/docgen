package io.github.brunocorreiadev.docgen.backend.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.IncludedFile;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.PackagedFile;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Inventory, exclusions, limits and context packages (EP05-T01 to EP05-T06). */
class FileGuardianTest {

  @TempDir Path temp;

  private Path root;
  private ProjectInfo project;
  private SettingsService settings;

  @BeforeEach
  void setUp() throws IOException {
    root = Files.createDirectories(temp.resolve("repo")).toRealPath();
    project = new ProjectInfo(UUID.randomUUID(), "repo", root, false, Instant.EPOCH, Instant.EPOCH);
    settings = mock(SettingsService.class);
    rules(true, "");
  }

  private void rules(boolean gitignore, String patterns) {
    when(settings.get(project.id(), Settings.FILES_RESPECT_GITIGNORE))
        .thenReturn(Boolean.toString(gitignore));
    when(settings.get(project.id(), Settings.FILES_EXCLUDE_PATTERNS)).thenReturn(patterns);
  }

  private FileGuardian guardian() {
    return new FileGuardian(settings, FileLimits.DEFAULT);
  }

  private FileGuardian guardian(FileLimits limits) {
    return new FileGuardian(settings, limits);
  }

  private Path write(String relative, String content) throws IOException {
    Path file = root.resolve(relative);
    Files.createDirectories(file.getParent());
    return Files.writeString(file, content, StandardCharsets.UTF_8);
  }

  private static Map<String, ExclusionReason> excluded(Inventory inventory) {
    return inventory.excluded().stream()
        .collect(Collectors.toMap(ExcludedEntry::path, ExcludedEntry::reason));
  }

  @Test
  void listsReadableFilesSortedAndExcludesDefaultAndSensitiveEntries() throws IOException {
    write("src/App.java", "class App {}");
    write("README.md", "# repo");
    write(".env", "SECRET=1");
    write("keys/server.pem", "x");
    write(".git/config", "[core]");
    write("node_modules/lib/index.js", "x");
    write("target/classes/App.class", "x");

    Inventory inventory = guardian().inventory(project);

    assertThat(inventory.files())
        .extracting(InventoryEntry::path)
        .containsExactly("README.md", "src/App.java");
    assertThat(excluded(inventory))
        .containsEntry(".env", ExclusionReason.SENSITIVE_FILE)
        .containsEntry("keys/server.pem", ExclusionReason.SENSITIVE_FILE)
        .containsEntry(".git/", ExclusionReason.DEFAULT_DIRECTORY)
        .containsEntry("node_modules/", ExclusionReason.DEFAULT_DIRECTORY)
        .containsEntry("target/", ExclusionReason.DEFAULT_DIRECTORY);
    assertThat(inventory.truncated()).isFalse();
  }

  @Test
  void respectsGitignoreIncludingNestedFilesAndNegation() throws IOException {
    write(".gitignore", "*.log\nbuild-output/\n!keep.log\n/root-only.txt\n");
    write("app.log", "x");
    write("keep.log", "x");
    write("root-only.txt", "x");
    write("sub/root-only.txt", "x");
    write("build-output/a.txt", "x");
    write("sub/.gitignore", "local.txt\n!app.log\n");
    write("sub/local.txt", "x");
    write("sub/app.log", "x");
    write("sub/kept.txt", "x");

    Inventory inventory = guardian().inventory(project);

    assertThat(inventory.files())
        .extracting(InventoryEntry::path)
        .containsExactly(
            ".gitignore",
            "keep.log",
            "sub/.gitignore",
            "sub/app.log",
            "sub/kept.txt",
            "sub/root-only.txt");
    assertThat(excluded(inventory))
        .containsEntry("app.log", ExclusionReason.GITIGNORE)
        .containsEntry("root-only.txt", ExclusionReason.GITIGNORE)
        .containsEntry("build-output/", ExclusionReason.GITIGNORE)
        .containsEntry("sub/local.txt", ExclusionReason.GITIGNORE);
  }

  @Test
  void gitignoreCanBeTurnedOffButProjectRulesStillApply() throws IOException {
    rules(false, "docs/\n*.csv\n");
    write(".gitignore", "*.log\n");
    write("app.log", "x");
    write("data.csv", "x");
    write("docs/guide.md", "x");

    Inventory inventory = guardian().inventory(project);

    assertThat(inventory.files())
        .extracting(InventoryEntry::path)
        .containsExactly(".gitignore", "app.log");
    assertThat(excluded(inventory))
        .containsEntry("data.csv", ExclusionReason.PROJECT_RULE)
        .containsEntry("docs/", ExclusionReason.PROJECT_RULE);
  }

  @Test
  void neverFollowsSymbolicLinksInsideOrOutsideTheRoot() throws IOException {
    Path outside = Files.createDirectories(temp.resolve("outside"));
    Files.writeString(outside.resolve("secret.txt"), "outside content");
    write("a.txt", "inside");
    try {
      Files.createSymbolicLink(root.resolve("to-outside"), outside);
      Files.createSymbolicLink(root.resolve("file-link.txt"), outside.resolve("secret.txt"));
      Files.createSymbolicLink(root.resolve("loop"), root);
    } catch (UnsupportedOperationException | IOException e) {
      assumeThat(false).as("symbolic links not available: " + e).isTrue();
    }

    Inventory inventory = guardian().inventory(project);
    ContextPackage pack = guardian().contextPackage(project, inventory);

    assertThat(inventory.files()).extracting(InventoryEntry::path).containsExactly("a.txt");
    assertThat(excluded(inventory))
        .containsEntry("to-outside", ExclusionReason.SYMBOLIC_LINK)
        .containsEntry("file-link.txt", ExclusionReason.SYMBOLIC_LINK)
        .containsEntry("loop", ExclusionReason.SYMBOLIC_LINK);
    assertThat(pack.files()).extracting(PackagedFile::content).containsExactly("inside");
  }

  @Test
  void aFileReplacedByALinkAfterTheInventoryIsNotRead() throws IOException {
    Path outside = Files.writeString(temp.resolve("outside.txt"), "outside content");
    Path file = write("a.txt", "inside");
    Inventory inventory = guardian().inventory(project);
    Files.delete(file);
    try {
      Files.createSymbolicLink(file, outside);
    } catch (UnsupportedOperationException | IOException e) {
      assumeThat(false).as("symbolic links not available: " + e).isTrue();
    }

    ContextPackage pack = guardian().contextPackage(project, inventory);

    assertThat(pack.files()).isEmpty();
    assertThat(pack.report().excluded())
        .contains(new ExcludedEntry("a.txt", ExclusionReason.UNREADABLE));
  }

  @Test
  void aFolderReplacedByALinkAfterTheInventoryIsNotRead() throws IOException {
    Path outside = Files.createDirectories(temp.resolve("outside"));
    Files.writeString(outside.resolve("a.txt"), "outside content");
    write("docs/a.txt", "inside");
    Inventory inventory = guardian().inventory(project);
    Files.delete(root.resolve("docs/a.txt"));
    Files.delete(root.resolve("docs"));
    try {
      Files.createSymbolicLink(root.resolve("docs"), outside);
    } catch (UnsupportedOperationException | IOException e) {
      assumeThat(false).as("symbolic links not available: " + e).isTrue();
    }

    ContextPackage pack = guardian().contextPackage(project, inventory);

    assertThat(pack.files()).isEmpty();
    assertThat(pack.report().excluded())
        .contains(new ExcludedEntry("docs/a.txt", ExclusionReason.SYMBOLIC_LINK));
  }

  @Test
  void respectsDepthAndEntryLimits() throws IOException {
    write("a/b/c/d/deep.txt", "x");
    write("a/shallow.txt", "x");

    Inventory byDepth = guardian(new FileLimits(1000, 2, 1000, 10_000, 100)).inventory(project);

    assertThat(byDepth.files()).extracting(InventoryEntry::path).containsExactly("a/shallow.txt");
    assertThat(excluded(byDepth)).containsEntry("a/b/c/", ExclusionReason.DEPTH_LIMIT);

    for (int i = 0; i < 20; i++) {
      write("many/f" + i + ".txt", "x");
    }
    Inventory byCount = guardian(new FileLimits(10, 32, 1000, 10_000, 100)).inventory(project);
    assertThat(byCount.truncated()).isTrue();
    assertThat(byCount.files().size()).isLessThan(10);
  }

  @Test
  void packageSkipsBinariesLargeFilesAndRedactsSecrets() throws IOException {
    write("README.md", "# Repo\n");
    write("config.yml", "password: hunter2-real\nname: app\n");
    Files.write(root.resolve("image.png"), new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 1, 2});
    Files.write(root.resolve("latin1.txt"), new byte[] {'c', 'a', 'f', (byte) 0xE9});
    write("big.txt", "x".repeat(2_000));

    ContextPackage pack =
        guardian(new FileLimits(1000, 32, 1_000, 100_000, 100)).contextPackage(project);

    assertThat(pack.files())
        .extracting(PackagedFile::path)
        .containsExactly("README.md", "config.yml");
    assertThat(pack.files().get(1).content()).isEqualTo("password: [REDACTED]\nname: app\n");
    assertThat(pack.report().included())
        .containsExactly(
            new IncludedFile("README.md", 7, 0), new IncludedFile("config.yml", 33, 1));
    assertThat(pack.report().redactions()).isEqualTo(1);
    assertThat(pack.report().excluded())
        .contains(
            new ExcludedEntry("image.png", ExclusionReason.BINARY),
            new ExcludedEntry("latin1.txt", ExclusionReason.BINARY),
            new ExcludedEntry("big.txt", ExclusionReason.TOO_LARGE));
    assertThat(pack.report().truncated()).isFalse();
  }

  @Test
  void packageStopsAtItsLimitsInPriorityOrder() throws IOException {
    write("src/deep/Z.java", "z".repeat(300));
    write("src/A.java", "a".repeat(300));
    write("pom.xml", "<project/>");
    write("README.md", "# r");

    ContextPackage bySize =
        guardian(new FileLimits(1000, 32, 1_000, 700, 100)).contextPackage(project);

    assertThat(bySize.files())
        .extracting(PackagedFile::path)
        .containsExactly("README.md", "pom.xml", "src/A.java");
    assertThat(bySize.report().excluded())
        .contains(new ExcludedEntry("src/deep/Z.java", ExclusionReason.TOTAL_SIZE_LIMIT));
    assertThat(bySize.report().truncated()).isTrue();

    ContextPackage byCount =
        guardian(new FileLimits(1000, 32, 1_000, 100_000, 2)).contextPackage(project);
    assertThat(byCount.files())
        .extracting(PackagedFile::path)
        .containsExactly("README.md", "pom.xml");
    assertThat(byCount.report().excluded())
        .contains(new ExcludedEntry("src/A.java", ExclusionReason.FILE_COUNT_LIMIT));
  }

  @Test
  void jsonCostCountsEscapes() {
    assertThat(FileGuardian.jsonCost("ab")).isEqualTo(4);
    assertThat(FileGuardian.jsonCost("a\"\n")).isEqualTo(7);
    assertThat(FileGuardian.jsonCost("\u0001")).isEqualTo(8);
    assertThat(FileGuardian.jsonCost("é")).isEqualTo(4);
  }

  @Test
  void aByteOrderMarkIsDropped() throws IOException {
    Files.write(
        root.resolve("bom.txt"), new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'h', 'i'});

    ContextPackage pack = guardian().contextPackage(project);

    assertThat(pack.files()).extracting(PackagedFile::content).containsExactly("hi");
  }

  @Test
  void theReaderRedactsAndKeepsLineNumbers() throws IOException {
    write(
        "notes.txt",
        "one\n-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\nfive\npassword=hunter22\n");

    var file = guardian().reader(project, guardian().inventory(project)).read("notes.txt");

    assertThat(file).isPresent();
    assertThat(file.get().redactions()).isEqualTo(2);
    assertThat(file.get().content().split("\n", -1))
        .containsExactly("one", "[REDACTED]", "", "", "five", "password=[REDACTED]", "");
  }

  @Test
  void theReaderRefusesWhatTheInventoryLeftOut() throws IOException {
    write(".gitignore", "private/\n");
    write("private/plan.md", "secret plan");
    write(".env", "TOKEN=abcdef123456");
    write("image.bin", "a\0b");
    write("App.java", "class App {}");
    var reader = guardian().reader(project, guardian().inventory(project));

    assertThat(reader.read("App.java")).isPresent();
    for (String refused :
        List.of(
            "private/plan.md",
            ".env",
            "image.bin",
            "missing.txt",
            "../repo/App.java",
            root + "/App.java")) {
      assertThat(reader.read(refused)).as(refused).isEmpty();
    }
  }

  @Test
  void whatTheInventoryLeavesOutMayNotBeWrittenEitherEvenBeforeItExists() throws IOException {
    write(".gitignore", "*.log\n/generated/\n");
    write("sub/.gitignore", "local.txt\n");
    rules(true, "private/");
    FileGuardian guardian = guardian();

    for (String allowed : List.of("src/New.java", "sub/other.txt", ".gitignore", "local.txt")) {
      assertThat(guardian.exclusionOf(project, allowed)).as(allowed).isEmpty();
    }
    // The name is compared without case: .GIT is .git on macOS and Windows.
    for (String hidden :
        List.of(".git/config", ".GIT/hooks/pre-commit", "sub/.git", "git~1/config", "target/x")) {
      assertThat(guardian.exclusionOf(project, hidden))
          .as(hidden)
          .contains(ExclusionReason.DEFAULT_DIRECTORY);
    }
    for (String secret : List.of(".env", "keys/server.pem", ".ssh/config")) {
      assertThat(guardian.exclusionOf(project, secret))
          .as(secret)
          .contains(ExclusionReason.SENSITIVE_FILE);
    }
    for (String ignored : List.of("app.log", "generated/A.java", "sub/local.txt", "private/a")) {
      assertThat(guardian.exclusionOf(project, ignored)).as(ignored).isPresent();
    }
  }

  @Test
  void theInventoryKnowsWhenAFileChanged() throws IOException {
    Path file = write("App.java", "class A {}");
    long before = guardian().inventory(project).files().getFirst().modifiedNanos();
    Files.setLastModifiedTime(file, FileTime.fromMillis(before / 1_000_000 + 5_000));

    assertThat(guardian().inventory(project).files().getFirst().modifiedNanos())
        .isGreaterThan(before);
  }

  // ---------- Snapshots: is this still what a result is about? ----------

  @Test
  void aSnapshotIsAboutTheContentAndNotAboutTheTime() throws IOException {
    Path app = write("src/App.java", "class App {}");
    write("logo.png", "\0\1\2");
    String first = snapshot(guardian()).sha256();

    write("src/App.java", "class Api {}");
    ContentSnapshot edited = snapshot(guardian());
    assertThat(edited.sha256()).as("the same size").isNotEqualTo(first);
    write("src/App.java", "class App {}");
    Files.setLastModifiedTime(app, FileTime.from(Instant.EPOCH));
    ContentSnapshot back = snapshot(guardian());
    assertThat(back.sha256()).isEqualTo(first);
    assertThat(edited.changedSince(back)).containsExactly("src/App.java");

    write("logo.png", "\0\1\3");
    write("src/New.java", "");
    Files.delete(app);
    assertThat(snapshot(guardian()).changedSince(back))
        .as("binary, added and deleted files too")
        .containsExactly("logo.png", "src/App.java", "src/New.java");
  }

  @Test
  void aSnapshotLeavesOutWhatTheInventoryDoes() throws IOException {
    write(".gitignore", "build.log\n");
    write("a.txt", "a");
    String before = snapshot(guardian()).sha256();

    write("build.log", "noise");
    write("target/App.class", "x");
    write(".env", "MODE=test");
    assertThat(snapshot(guardian()).sha256()).isEqualTo(before);
  }

  @Test
  void thereIsNoSnapshotOfAProjectThatCannotBeReadWhole() throws IOException {
    write("a.txt", "a");
    write("b.txt", "b");
    FileLimits d = FileLimits.DEFAULT;
    FileLimits one =
        new FileLimits(1, d.maxDepth(), d.maxFileBytes(), d.maxPackageCost(), d.maxPackageFiles());
    assertThat(guardian(one).snapshot(project)).isEmpty();

    ProjectInfo gone =
        new ProjectInfo(
            project.id(), "gone", root.resolve("gone"), false, Instant.EPOCH, Instant.EPOCH);
    assertThat(guardian().snapshot(gone)).isEmpty();
  }

  @Test
  void aVeryLargeFileIsToldByItsSizeAndTime() throws IOException {
    Path data = root.resolve("data.bin");
    Files.write(data, new byte[9 * 1024 * 1024]);
    Files.setLastModifiedTime(data, FileTime.from(Instant.EPOCH));
    String before = snapshot(guardian()).sha256();
    assertThat(snapshot(guardian()).sha256()).isEqualTo(before);

    Files.setLastModifiedTime(data, FileTime.from(Instant.EPOCH.plusSeconds(1)));
    assertThat(snapshot(guardian()).sha256()).isNotEqualTo(before);
  }

  private ContentSnapshot snapshot(FileGuardian guardian) {
    return guardian.snapshot(project).orElseThrow();
  }
}
