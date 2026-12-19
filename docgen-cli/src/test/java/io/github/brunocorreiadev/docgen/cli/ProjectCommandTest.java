package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen project add|list|inspect} on the real Core: encrypted database, path policy and
 * file guardian. One Core for the class; every test starts with no project.
 */
class ProjectCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir static Path dataDirectory;
  private static InProcessCore core;

  @TempDir Path workspace;
  private Path repository;

  @BeforeAll
  static void openCore() {
    core = InProcessCore.open(dataDirectory);
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  @BeforeEach
  void setUp() throws Exception {
    ProjectService projects = core.service(ProjectService.class);
    projects.list().forEach(p -> projects.remove(p.id()));
    repository = Files.createDirectories(workspace.resolve("shop"));
    Files.writeString(repository.resolve("README.md"), "# Shop\n");
    Files.createDirectories(repository.resolve("src"));
    Files.writeString(repository.resolve("src/App.java"), "class App {}\n");
    Files.writeString(repository.resolve(".env"), "TOKEN=secret\n");
  }

  private CliRunner cliIn(Path directory) {
    return new CliRunner(directory).sharedCore(core);
  }

  @Test
  void addRegistersTheCurrentDirectoryUnderItsName() {
    Result result = cliIn(repository).run("project", "add");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out()).contains("Registered project shop", "Writes:");
    assertThat(core.service(ProjectService.class).list())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.name()).isEqualTo("shop");
          assertThat(p.repositoryWriteAllowed()).isFalse();
        });
  }

  @Test
  void addTakesARelativePathAndANameAndPrintsTheApiProjectInJson() throws Exception {
    Result result =
        cliIn(workspace).run("project", "add", "shop", "--name", "Shop API", "-o", "json");

    assertThat(result.exitCode()).isZero();
    JsonNode project = JSON.readTree(result.out());
    assertThat(project.get("name").asString()).isEqualTo("Shop API");
    // A plain absolute path, not a file:// URI, as the Project schema says.
    assertThat(project.get("repositoryPath").asString())
        .isEqualTo(repository.toRealPath().toString());
    assertThat(project.get("repositoryWriteAllowed").asBoolean()).isFalse();
    assertThat(project.get("createdAt").asString()).endsWith("Z");
    assertThat(project.propertyNames())
        .containsExactly(
            "id", "name", "repositoryPath", "repositoryWriteAllowed", "createdAt", "updatedAt");
  }

  @Test
  void addingTheSameRepositoryTwiceIsAConflict() {
    cliIn(repository).run("project", "add");

    Result again = cliIn(repository).run("project", "add", "-o", "json");

    assertThat(again.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(again.out()).isEmpty();
    assertThat(JSON.readTree(again.err()).at("/error/code").asString()).isEqualTo("PROJECT_EXISTS");
  }

  @Test
  void addRefusesAPathThatIsNotADirectory() {
    Result result = cliIn(workspace).run("project", "add", "missing");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains("No directory at");
  }

  @Test
  void listShowsShortIdsInTextAndAnApiPageInJson() {
    cliIn(repository).run("project", "add");

    Result text = cliIn(workspace).run("project", "list");
    Result json = cliIn(workspace).run("project", "list", "-o", "json");

    ProjectInfo project = core.service(ProjectService.class).list().getFirst();
    assertThat(text.out())
        .contains("ID", "NAME", "REPOSITORY", project.id().toString().substring(0, 8), "shop");
    JsonNode page = JSON.readTree(json.out());
    assertThat(page.get("items")).hasSize(1);
    assertThat(page.get("items").get(0).get("id").asString()).isEqualTo(project.id().toString());
    assertThat(page.has("nextCursor")).isTrue();
    assertThat(page.get("nextCursor").isNull()).isTrue();
  }

  @Test
  void listWithoutProjectsSaysHowToAddOne() {
    Result result = cliIn(workspace).run("project", "list");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out()).contains("No projects yet.", "docgen project add");
  }

  @Test
  void inspectFindsTheProjectOfTheWorkingDirectoryAndCountsWhatItLeavesOut() throws Exception {
    cliIn(repository).run("project", "add");

    Result result = cliIn(repository.resolve("src")).run("project", "inspect", "-o", "json");

    assertThat(result.exitCode()).isZero();
    JsonNode inspection = JSON.readTree(result.out());
    assertThat(inspection.get("repositoryStatus").asString()).isEqualTo("AVAILABLE");
    assertThat(inspection.get("includedFiles").asInt()).isEqualTo(2);
    // .env never reaches a model (threat model T-03): it is excluded as a sensitive file.
    assertThat(inspection.at("/excluded/byReason/SENSITIVE_FILE").asInt()).isEqualTo(1);
    assertThat(inspection.get("extensions").findValuesAsString("extension"))
        .containsExactly("java", "md");
  }

  @Test
  void inspectInTextNamesTheProjectAndTheReasons() {
    cliIn(repository).run("project", "add");

    Result result = cliIn(workspace).run("project", "inspect", "shop");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out())
        .contains("Project:", "shop", "Included:      2 files", ".java", "SENSITIVE_FILE");
  }

  @Test
  void inspectOfAMovedRepositoryReportsItWithoutFailing() throws Exception {
    cliIn(repository).run("project", "add");
    Files.move(repository, workspace.resolve("moved"));

    Result result = cliIn(workspace).run("project", "inspect", "shop");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out()).contains("MISSING");
    assertThat(result.err()).contains("warning:", "moved or deleted");
  }

  @Test
  void inspectOutsideAnyProjectIsNotFoundWithAHint() {
    Result result = cliIn(workspace).run("project", "inspect");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(result.err()).contains("not inside a registered project", "docgen project add .");
  }

  @Test
  void projectAloneShowsItsUsageAsAUsageError() {
    Result result = cliIn(workspace).run("project");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains("add", "list", "inspect");
  }

  @Test
  void theOutputOptionWorksBeforeOrAfterTheSubcommand() {
    cliIn(repository).run("project", "add");

    Result before = cliIn(workspace).run("-o", "json", "project", "list");
    Result after = cliIn(workspace).run("project", "list", "--output", "json");

    assertThat(JSON.readTree(before.out()).get("items")).hasSize(1);
    assertThat(after.out()).isEqualTo(before.out());
  }
}
