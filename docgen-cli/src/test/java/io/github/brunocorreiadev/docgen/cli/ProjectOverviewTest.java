package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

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

  @Test
  void withoutProjectsItSaysHowToRegisterOne() {
    assertThat(cli().run("project", "recent").out()).contains("docgen project add");
    assertThat(JSON.readTree(cli().run("project", "recent", "-o", "json").out()).isEmpty())
        .isTrue();
  }
}
