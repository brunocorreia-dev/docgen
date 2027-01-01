package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code docgen project recent|summary} on the real Core, without the engine. */
class ProjectOverviewTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static ProjectService projects;
  private static TaskService tasks;

  @TempDir Path workspace;

  @BeforeAll
  static void openCore() {
    core = InProcessCore.open(dataDirectory);
    projects = core.service(ProjectService.class);
    tasks = core.service(TaskService.class);
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  @BeforeEach
  void noProjects() {
    for (ProjectInfo project : projects.list()) {
      tasks.list(TaskQuery.firstPage().withProject(project.id())).items().stream()
          .filter(task -> !task.state().isFinal())
          .forEach(task -> tasks.cancel(task.id()));
      projects.remove(project.id());
    }
  }

  private CliRunner cli() {
    return new CliRunner(workspace).sharedCore(core);
  }

  private UUID project(String name) throws Exception {
    return projects.create(name, Files.createDirectories(workspace.resolve(name)).toString()).id();
  }

  @Test
  void theLatestChangeComesFirstAndSaysWhatItWas() throws Exception {
    UUID registered = project("registered");
    UUID planned = project("planned");
    UUID noted = project("noted");
    UUID allowed = project("allowed");
    projects.setRepositoryWriteAllowed(allowed, true);
    UUID task = tasks.create(planned, "Add a health endpoint\nand document it").id();
    UUID note =
        core.service(MemoryService.class)
            .create(new NoteContent(MemoryCategory.DECISION, noted, "Tabs or spaces", "Spaces."))
            .info()
            .id();

    Result text = cli().run("project", "recent");
    JsonNode found = JSON.readTree(cli().run("project", "recent", "-o", "json").out());

    assertThat(text.exitCode()).isZero();
    assertThat(text.out())
        .contains("note " + note.toString().substring(0, 8) + ": Tabs or spaces")
        .contains("task " + task.toString().substring(0, 8) + ": Add a health endpoint…")
        .contains("the project was changed", "the project was registered");
    assertThat(found.valueStream().map(row -> row.at("/project/id").asString()))
        .containsExactly(
            noted.toString(), planned.toString(), allowed.toString(), registered.toString());
    assertThat(found.valueStream().map(row -> row.at("/latestChange/kind").asString()))
        .containsExactly("NOTE", "TASK", "PROJECT_CHANGED", "PROJECT_REGISTERED");
    assertThat(found.at("/1/latestChange/id").asString()).isEqualTo(task.toString());
    assertThat(found.at("/3/latestChange/at").asString())
        .isEqualTo(found.at("/3/project/createdAt").asString());
  }

  @Test
  void theLimitKeepsTheLatest() throws Exception {
    project("first");
    project("second");

    Result one = cli().run("project", "recent", "--limit=1");

    assertThat(one.out()).contains("second").doesNotContain("first");
    assertThat(cli().run("project", "recent", "--limit=0").exitCode()).isEqualTo(ExitCodes.USAGE);
  }

  /** A Maven module that depends on another, a file that is never read, and a README. */
  private Path shop() throws Exception {
    Path shop = Files.createDirectories(workspace.resolve("shop"));
    Files.writeString(shop.resolve("README.md"), "# Shop\n");
    Files.writeString(shop.resolve(".env"), "TOKEN=secret\n");
    Files.writeString(
        shop.resolve("pom.xml"),
        """
        <project>
          <modelVersion>4.0.0</modelVersion>
          <groupId>com.example</groupId>
          <artifactId>shop</artifactId>
          <version>1.0.0</version>
        </project>
        """);
    Path sources = Files.createDirectories(shop.resolve("src/main/java"));
    Files.writeString(sources.resolve("App.java"), "class App {}\n");
    return shop;
  }

  @Test
  void theSummarySaysWhatTheProjectIsAndWhatDocGenMayDoInIt() throws Exception {
    Path shop = shop();
    UUID id = projects.create(null, shop.toString()).id();
    UUID task = tasks.create(id, "Add a health endpoint").id();
    CommandService commands = core.service(CommandService.class);
    commands.declare(id, new CommandDraft("test", List.of("mvn", "test"), 300, true, false));

    Result text = new CliRunner(shop).sharedCore(core).run("project", "summary");
    JsonNode found = JSON.readTree(cli().run("project", "summary", "shop", "-o", "json").out());

    assertThat(text.exitCode()).isZero();
    assertThat(text.out())
        .contains("3 files DocGen may read", "1 path left out")
        .contains("Java (1 file)")
        .contains("Maven")
        .contains("README.md")
        .contains("not allowed: DocGen only reads this repository")
        .contains("off: DocGen runs none of test")
        .contains(task.toString().substring(0, 8), "Add a health endpoint");
    assertThat(found.at("/project/id").asString()).isEqualTo(id.toString());
    assertThat(found.at("/inspection/includedFiles").asInt()).isEqualTo(3);
    assertThat(found.at("/architecture/modules/0/name").asString()).isEqualTo("com.example:shop");
    assertThat(found.at("/commands/enabled").asBoolean()).isFalse();
    assertThat(found.at("/lastTasks/0/id").asString()).isEqualTo(task.toString());

    projects.setRepositoryWriteAllowed(id, true);
    commands.setEnabled(id, true);

    assertThat(cli().run("project", "summary", "shop").out())
        .contains("allowed: every change is shown and asked before it is written")
        .contains("on: test");
  }

  @Test
  void aRepositoryThatIsGoneIsAStateAndNotAFailure() throws Exception {
    Path shop = shop();
    UUID id = projects.create(null, shop.toString()).id();
    Path elsewhere = workspace.resolve("elsewhere");
    Files.move(shop, elsewhere);

    Result neverMapped = cli().run("project", "summary", id.toString());

    assertThat(neverMapped.exitCode()).isZero();
    assertThat(neverMapped.out()).contains("the repository is MISSING", "No task yet");
    assertThat(neverMapped.err()).contains("docgen project add");

    Files.move(elsewhere, shop);
    cli().run("project", "summary", id.toString());
    Files.move(shop, elsewhere);
    Result mapped = cli().run("project", "summary", id.toString());

    assertThat(mapped.exitCode()).isZero();
    assertThat(mapped.out()).contains("the last one DocGen made", "Maven");
  }

  @Test
  void withoutProjectsItSaysHowToRegisterOne() {
    assertThat(cli().run("project", "recent").out()).contains("docgen project add");
    assertThat(JSON.readTree(cli().run("project", "recent", "-o", "json").out()).isEmpty())
        .isTrue();
  }
}
