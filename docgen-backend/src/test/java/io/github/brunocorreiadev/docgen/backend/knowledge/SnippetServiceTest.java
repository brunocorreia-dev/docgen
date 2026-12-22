package io.github.brunocorreiadev.docgen.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assumptions.assumeThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException.Reason;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetResult.Snippet;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Snippet search over a real repository with the real guardian (B6-T4). The security tests are the
 * phase's acceptance criterion: nothing of an ignored or sensitive file reaches a snippet.
 */
class SnippetServiceTest {

  private static final String AWS_KEY = "AKIA" + "Q3EXAMPLEKEY7X9Z";

  @TempDir Path temp;

  private Path repo;
  private BackendContext backend;
  private UUID project;
  private SnippetService service;

  @BeforeEach
  void start() throws IOException {
    repo = Files.createDirectories(temp.resolve("repo"));
    backend = BackendContext.start(temp.resolve("data"));
    project = backend.bean(ProjectService.class).create("Repo", repo.toString()).id();
    service = backend.bean(SnippetService.class);
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  private Path write(String path, String content) throws IOException {
    Path file = repo.resolve(path);
    Files.createDirectories(file.getParent());
    return Files.writeString(file, content);
  }

  private SnippetResult search(String text) {
    return search(text, SnippetQuery.DEFAULT_TOKENS);
  }

  private SnippetResult search(String text, int maxTokens) {
    return service.search(new SnippetQuery(project, text, SnippetQuery.DEFAULT_LIMIT, maxTokens));
  }

  private static List<String> paths(SnippetResult result) {
    return result.snippets().stream().map(Snippet::path).toList();
  }

  @Test
  void findsCodeByTheWordsOfItsNames() throws IOException {
    write("src/PathPolicy.java", "class PathPolicy {\n  void refuseParentSegments() {}\n}\n");
    write("src/Other.java", "class Other {\n  void run() {}\n}\n");
    write("docs/uso.md", "# Autenticação\n\nComo o token é validado.\n");

    SnippetResult code = search("parent segments");
    assertThat(code.snippets()).hasSize(1);
    assertThat(code.snippets().getFirst())
        .returns("src/PathPolicy.java", Snippet::path)
        .returns(1, Snippet::startLine)
        .returns(3, Snippet::endLine)
        .returns("Java", Snippet::language)
        .returns("class PathPolicy", Snippet::label);
    assertThat(code.tokens()).isEqualTo(code.snippets().getFirst().tokens()).isPositive();
    assertThat(code.partial()).isFalse();
    assertThat(paths(search("AUTENTICACAO"))).containsExactly("docs/uso.md");
    assertThat(search("nonexistent").snippets()).isEmpty();
  }

  @Test
  void ignoredAndSensitiveFilesAreNeverSearched() throws IOException {
    write(".gitignore", "private/\n*.log\n");
    write("private/plan.md", "zebracorn plan");
    write("debug.log", "zebracorn log");
    write(".env", "ZEBRACORN=1");
    write("certs/server.pem", "zebracorn");
    write(".aws/credentials", "zebracorn");
    write("node_modules/lib/index.js", "zebracorn()");
    write("rules/notes.md", "zebracorn rules");
    write("image.bin", "zebracorn\0");
    write("huge.txt", "zebracorn ".repeat(30_000));
    write("package-lock.json", "{\"zebracorn\": 1}");
    backend.bean(SettingsService.class).set(project, Settings.FILES_EXCLUDE_PATTERNS, "rules/");
    write("src/open.txt", "zebracorn in the open");

    assertThat(paths(search("zebracorn"))).containsExactly("src/open.txt");
  }

  @Test
  void filesOutsideTheRepositoryAreNotReachedThroughLinks() throws IOException {
    Path outside = Files.createDirectories(temp.resolve("outside"));
    Files.writeString(outside.resolve("secret.txt"), "zebracorn outside");
    write("a.txt", "nothing");
    try {
      Files.createSymbolicLink(repo.resolve("link"), outside);
      Files.createSymbolicLink(repo.resolve("link.txt"), outside.resolve("secret.txt"));
    } catch (IOException | UnsupportedOperationException e) {
      assumeThat(false).as("the system lets this user create links").isTrue();
    }

    assertThat(search("zebracorn").snippets()).isEmpty();
  }

  @Test
  void secretsAreReplacedAndCannotBeGuessed() throws IOException {
    write(
        "config.yml",
        "database:\n  password: hunter2hunter2\naws: " + AWS_KEY + "\nregion: sa-east-1\n");

    SnippetResult result = search("database password region");

    assertThat(result.snippets()).hasSize(1);
    assertThat(result.snippets().getFirst().text())
        .contains("password: [REDACTED]", "aws: [REDACTED]", "region: sa-east-1")
        .doesNotContain("hunter2", AWS_KEY);
    // The index holds the words after redaction: a right guess looks like a wrong one.
    assertThat(search("hunter2hunter2").snippets()).isEmpty();
    assertThat(search(AWS_KEY).snippets()).isEmpty();
  }

  @Test
  void aKeyLongerThanAChunkIsRedactedBeforeTheFileIsCut() throws IOException {
    String body = "MIIEvQIBADANBgkqhkiG9w0BAQEFAASC\n".repeat(200);
    write(
        "notes.txt",
        "alpha\n-----BEGIN PRIVATE KEY-----\n" + body + "-----END PRIVATE KEY-----\nomega\n");

    assertThat(search("MIIEvQIBADANBgkqhkiG9w0BAQEFAASC").snippets()).isEmpty();
    SnippetResult result = search("alpha omega");
    assertThat(result.snippets()).isNotEmpty();
    assertThat(result.snippets()).noneMatch(s -> s.text().contains("MIIE"));
    // The line after the key keeps its number in the file.
    assertThat(result.snippets()).anyMatch(s -> s.text().endsWith("omega") && s.endLine() == 204);
  }

  @Test
  void theAnswerFollowsTheFilesOnDisk() throws IOException {
    Path file = write("a.txt", "first version zebracorn");
    assertThat(paths(search("zebracorn"))).containsExactly("a.txt");

    write("a.txt", "second version, without the word");
    write("b.txt", "zebracorn moved here");
    assertThat(paths(search("zebracorn"))).containsExactly("b.txt");

    Files.delete(repo.resolve("b.txt"));
    assertThat(search("zebracorn").snippets()).isEmpty();

    // A file that becomes ignored leaves the index too.
    assertThat(paths(search("second"))).containsExactly("a.txt");
    write(".gitignore", file.getFileName() + "\n");
    assertThat(paths(search("second"))).isEmpty();
  }

  @Test
  void theBudgetIsNeverPassedAndNoFileTakesItAlone() throws IOException {
    String block = "zebracorn " + "word ".repeat(150) + "\n";
    write("big.txt", (block + "\n").repeat(60));
    for (int i = 0; i < 10; i++) {
      write("f" + i + ".txt", block);
    }

    SnippetResult result = search("zebracorn", 2_000);

    assertThat(result.tokens()).isLessThanOrEqualTo(2_000).isGreaterThan(1_000);
    assertThat(result.tokens())
        .isEqualTo(result.snippets().stream().mapToInt(Snippet::tokens).sum());
    SnippetResult all =
        service.search(
            new SnippetQuery(
                project, "zebracorn", SnippetQuery.MAX_LIMIT, SnippetQuery.MAX_TOKENS));
    assertThat(paths(all).stream().filter("big.txt"::equals)).hasSize(SnippetService.MAX_PER_FILE);
    assertThat(paths(all)).hasSize(10 + SnippetService.MAX_PER_FILE);
  }

  @Test
  void refusesQueriesItCannotRun() throws IOException {
    write("a.txt", "text");
    assertThatExceptionOfType(KnowledgeException.class)
        .isThrownBy(() -> search("the ... !"))
        .returns(Reason.INVALID_QUERY, KnowledgeException::reason);
    assertThatExceptionOfType(KnowledgeException.class).isThrownBy(() -> search(" "));
    assertThatExceptionOfType(KnowledgeException.class).isThrownBy(() -> search("text", 99));
    Files.move(repo, temp.resolve("away"));
    assertThatExceptionOfType(KnowledgeException.class)
        .isThrownBy(() -> search("text"))
        .returns(Reason.REPOSITORY_UNAVAILABLE, KnowledgeException::reason);
  }

  // ---------- The index alone ----------

  @Test
  void onlyChangedFilesAreReadAgain() {
    Map<String, String> files = new TreeMap<>(Map.of("a.txt", "alpha", "b.txt", "beta"));
    SnippetIndex index = new SnippetIndex(SnippetIndex.Limits.DEFAULT);
    List<InventoryEntry> first =
        List.of(new InventoryEntry("a.txt", 5, 1), new InventoryEntry("b.txt", 4, 1));

    assertThat(index.update(first, files::get)).isEqualTo(2);
    assertThat(index.update(first, files::get)).isZero();
    files.put("b.txt", "gama");
    assertThat(
            index.update(List.of(first.getFirst(), new InventoryEntry("b.txt", 4, 2)), files::get))
        .isOne();
    assertThat(index.search(List.of("beta"))).isEmpty();
    assertThat(index.search(List.of("gama"))).hasSize(1);
  }

  @Test
  void aRepositoryOverTheLimitIsIndexedFromTheRootAndSaysSo() {
    SnippetIndex index = new SnippetIndex(new SnippetIndex.Limits(100, 1_000, 60));
    List<InventoryEntry> files =
        List.of(
            new InventoryEntry("deep/er/a.txt", 50, 1),
            new InventoryEntry("b.txt", 50, 1),
            new InventoryEntry("c.txt", 50, 1),
            new InventoryEntry("over-the-file-limit.txt", 61, 1));

    index.update(files, path -> "word" + " ".repeat(46));

    assertThat(index.truncated()).isTrue();
    assertThat(index.search(List.of("word")))
        .extracting(SnippetIndex.Hit::path)
        .containsExactly("b.txt", "c.txt");
    index.update(files.subList(1, 4), path -> "word");
    assertThat(index.truncated()).as("a file over the file limit is not a missing part").isFalse();
  }

  @Test
  void theDictionaryHasABound() {
    SnippetIndex index = new SnippetIndex(new SnippetIndex.Limits(1_000_000, 100, 100_000));
    String many = IntStream.range(0, 500).mapToObj(i -> "w" + i).reduce("", (a, b) -> a + " " + b);

    index.update(List.of(new InventoryEntry("a.txt", many.length(), 1)), path -> many);

    assertThat(index.truncated()).isTrue();
    assertThat(index.search(List.of("w1"))).hasSize(1);
    assertThat(index.search(List.of("w499"))).isEmpty();
  }
}
