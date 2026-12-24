package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.agents.AgentTool.ToolFailure;
import io.github.brunocorreiadev.docgen.backend.agents.AgentTool.ToolResult;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The tools on a real repository: what an agent can and cannot see. None of them may show an
 * ignored or sensitive file, a secret, or anything outside the project (T-40).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AgentToolsTest {

  private static final String SECRET = "aaaa-bbbb-cccc";

  @TempDir static Path temp;

  private BackendContext backend;
  private ProjectInfo project;
  private UUID task;

  @BeforeAll
  void start() throws IOException {
    Path root = Files.createDirectories(temp.resolve("repo"));
    write(root, "README.md", "# Shop\n\nSells books.\n");
    write(root, "src/shop/Cart.java", "class Cart {\n  void addBook() {}\n}\n");
    write(root, "src/shop/config.properties", "password = " + SECRET + "\nname = shop\n");
    write(root, "src/Long.txt", lines(500));
    write(root, "src/empty.txt", "");
    write(root, ".gitignore", "private/\n");
    write(root, "private/addBook.md", "addBook notes nobody shared");
    write(root, ".env", "addBook=" + SECRET);
    write(temp, "outside.txt", "outside");
    backend = BackendContext.start(temp.resolve("data"));
    project = backend.bean(ProjectService.class).create("shop", root.toString());
    task = backend.bean(TaskService.class).create(project.id(), "Sell more").id();
  }

  @AfterAll
  void stop() {
    backend.close();
  }

  @Test
  void listFilesShowsOneFolderAndOnlyCountsWhatIsHidden() {
    ToolResult root = run(ListFilesTool.class, "");

    assertThat(root.text()).contains("README.md (", "src/ (4 files)");
    assertThat(root.text()).doesNotContain(".env", "private");
    assertThat(root.text()).contains("not shown");
    assertThat(run(ListFilesTool.class, "./src/shop/").text())
        .contains("src/shop/Cart.java")
        .doesNotContain("README");
    assertThat(run(ListFilesTool.class, "/src").text()).contains("src/shop/ (2 files)");
    refused(ListFilesTool.class, "private");
    refused(ListFilesTool.class, "..");
  }

  @Test
  void readFileMasksSecretsAndPagesThroughALongFile() {
    assertThat(run(ReadFileTool.class, "src/shop/config.properties").text())
        .contains("name = shop", SecretRedactor.PLACEHOLDER)
        .doesNotContain(SECRET);

    ToolResult start = run(ReadFileTool.class, "src/Long.txt");
    assertThat(start.text()).startsWith("Lines 1 to ").contains("of 500", "line 1\n");
    int next = Integer.parseInt(start.text().replaceAll("(?s).*?with :([0-9]+) after.*", "$1"));
    assertThat(run(ReadFileTool.class, "src/Long.txt:" + next).text())
        .startsWith("Lines " + next + " to ")
        .contains("line " + next + "\n");
    assertThat(run(ReadFileTool.class, "src/empty.txt").text()).contains("empty");
    refused(ReadFileTool.class, "src/Long.txt:501");
  }

  @Test
  void readFileAnswersTheSameForAHiddenFileAndAMissingOne() {
    String missing = refused(ReadFileTool.class, "nothing.txt").replace("nothing.txt", "X");
    for (String path :
        new String[] {".env", "private/addBook.md", "../outside.txt", "src/../.env", ""}) {
      assertThat(refused(ReadFileTool.class, path).replace("\"" + path + "\"", "\"X\""))
          .isEqualTo(missing);
    }
    // A leading slash is only another spelling of the project's root, never the disk's.
    String outside = temp.resolve("outside.txt").toString().replace('\\', '/');
    assertThat(refused(ReadFileTool.class, outside)).contains("does not exist");
  }

  @Test
  void searchCodeFindsTheCodeAndNothingHidden() {
    ToolResult found = run(SearchCodeTool.class, "addBook");

    assertThat(found.text()).contains("src/shop/Cart.java:", "void addBook()");
    assertThat(found.text()).doesNotContain("private", ".env", SECRET);
    assertThat(run(SearchCodeTool.class, "zzzunknown").text()).contains("Nothing matches");
    refused(SearchCodeTool.class, "");
    refused(SearchCodeTool.class, "?!");
  }

  @Test
  void searchMemoryBringsActiveNotesWithoutSecretsAndNoProposal() {
    MemoryService memory = backend.bean(MemoryService.class);
    memory.create(
        new NoteContent(
            MemoryCategory.DECISION,
            project.id(),
            "Payments provider",
            "We chose Acme for payments.\npassword = " + SECRET));
    memory.agentWrite(
        new NoteContent(
            MemoryCategory.DECISION, project.id(), "Payments rumour", "Payments move to Other."),
        null);

    ToolResult found = run(SearchMemoryTool.class, "payments");

    assertThat(found.text()).contains("Payments provider", "Acme").doesNotContain(SECRET);
    assertThat(found.text()).doesNotContain("rumour", "Other");
    assertThat(run(SearchMemoryTool.class, "").text()).contains("No note");
  }

  @Test
  void searchMemoryHidesTheReportOfTheTaskAtWorkOnly() {
    MemoryService memory = backend.bean(MemoryService.class);
    UUID other = backend.bean(TaskService.class).create(project.id(), "Sell less").id();
    memory.endOfTask(
        project.id(), task, notes -> notes.report("Shelving of this task", "- test: passed"));
    memory.endOfTask(
        project.id(), other, notes -> notes.report("Shelving of another", "- lint: passed"));

    assertThat(run(SearchMemoryTool.class, "shelving").text())
        .contains("Shelving of another")
        .doesNotContain("of this task", "test: passed");
  }

  @Test
  void everyResultFitsTheRoomItWasGiven() {
    for (int tokens : new int[] {60, 150, 1000}) {
      assertThat(ToolText.tokens(run(ReadFileTool.class, "src/Long.txt", tokens).text()))
          .isLessThanOrEqualTo(tokens);
      assertThat(ToolText.tokens(run(ListFilesTool.class, "src", tokens).text()))
          .isLessThanOrEqualTo(tokens);
      assertThat(ToolText.tokens(run(SearchCodeTool.class, "line", tokens).text()))
          .isLessThanOrEqualTo(tokens);
    }
  }

  private ToolResult run(Class<? extends AgentTool> tool, String argument) {
    return run(tool, argument, 1000);
  }

  private ToolResult run(Class<? extends AgentTool> tool, String argument, int maxTokens) {
    FileGuardian guardian = backend.bean(FileGuardian.class);
    Inventory inventory = guardian.inventory(project);
    return backend
        .bean(tool)
        .run(
            new ToolContext(
                project, task, inventory, guardian.reader(project, inventory), maxTokens),
            argument);
  }

  private String refused(Class<? extends AgentTool> tool, String argument) {
    var message = new String[1];
    assertThatThrownBy(() -> run(tool, argument))
        .isInstanceOfSatisfying(ToolFailure.class, e -> message[0] = e.getMessage());
    return message[0];
  }

  private static String lines(int count) {
    return IntStream.rangeClosed(1, count)
        .mapToObj(i -> "line " + i)
        .collect(Collectors.joining("\n", "", "\n"));
  }

  private static void write(Path root, String path, String content) throws IOException {
    Path file = root.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }
}
