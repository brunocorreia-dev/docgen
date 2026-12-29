package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.io.IOException;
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
 * {@code docgen architecture} and {@code docgen project search} over a real Core and repository
 * (B6). This Core has no engine, which is the point: both work without one.
 */
class ArchitectureCommandTest {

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
    write("package.json", "{\"name\":\"shop\",\"workspaces\":[\"packages/*\"]}");
    write("packages/core/package.json", "{\"name\":\"@shop/core\",\"version\":\"2.0.0\"}");
    write(
        "packages/web/package.json",
        "{\"name\":\"@shop/web\",\"dependencies\":{\"@shop/core\":\"^2.0.0\",\"react\":\"^19\"}}");
    write("packages/core/src/stockPolicy.js", "function stockPolicy() {\n  return true;\n}\n");
    write("README.md", "# The shop\n");
    write(".env", "TOKEN=zebracorn");
    assertThat(cli().run("project", "add").exitCode()).isZero();
  }

  private void write(String path, String content) throws IOException {
    Path file = repository.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  private CliRunner cli() {
    return new CliRunner(repository).sharedCore(core);
  }

  @Test
  void showsTheModulesAndHowTheyDependOnEachOther() {
    Result result = cli().run("architecture");

    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(result.err()).isEmpty();
    assertThat(result.out())
        .contains("Modules", "Languages", "Technologies", "React", "Documentation", "The shop")
        .containsPattern("@shop/web +packages/web/package.json +- +1 +1 +@shop/core")
        .contains("None yet. 'docgen architecture --summary --model <name>' writes one.");
  }

  @Test
  void jsonIsTheContractsDocument() {
    JsonNode json = JSON.readTree(cli().run("architecture", "-o", "json").out());

    assertThat(json.get("modules")).hasSize(3);
    assertThat(json.at("/modules/2/internalDependencies/0").asString())
        .isEqualTo("packages/core/package.json");
    assertThat(json.get("analysis").isNull()).isTrue();
    assertThat(json.get("stale").asBoolean()).isFalse();
  }

  @Test
  void theMapIsWrittenToAFileInTheFormatOfItsName() throws IOException {
    Path markdown = workspace.resolve("map.md");
    Path json = workspace.resolve("map.json");

    Result text = cli().run("architecture", "--export", markdown.toString());
    cli().run("architecture", "--export", json.toString());

    assertThat(text.exitCode()).as(text.err()).isZero();
    assertThat(text.out()).contains("MODULE");
    assertThat(text.err()).contains("Written to " + markdown);
    assertThat(markdown)
        .content()
        .contains("# Architecture of shop", "## Modules", "## Languages")
        .contains("| @shop/web | packages/web/package.json |", "@shop/core |")
        .contains("| README | README.md | The shop |")
        .doesNotContain("zebracorn", "## Analysis");
    assertThat(JSON.readTree(json).at("/modules/0/name").asString()).isEqualTo("shop");
  }

  @Test
  void theListOfDependenciesIsNotWhatIsExported() {
    Result refused = cli().run("architecture", "--dependencies", "--export", "map.md");

    assertThat(refused.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(workspace.resolve("map.md")).doesNotExist();
  }

  @Test
  void listsTheDependencies() {
    Result text = cli().run("architecture", "--dependencies");
    assertThat(text.exitCode()).isZero();
    assertThat(text.out())
        .containsPattern("packages/web/package.json +react +\\^19")
        .containsPattern("@shop/core +\\^2\\.0\\.0 +\\S+ +packages/core/package.json");

    JsonNode json = JSON.readTree(cli().run("architecture", "--dependencies", "-o", "json").out());
    assertThat(json.get("dependencies")).hasSize(2);
  }

  @Test
  void aRepositoryThatIsAwayShowsTheLastMapWithAWarning() throws IOException {
    Path away = workspace.resolve("away");
    Files.move(repository, away);
    CliRunner outside = new CliRunner(workspace).sharedCore(core);

    Result never = outside.run("architecture", "shop");
    assertThat(never.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(never.err()).contains("The project's repository is not available");

    Files.move(away, repository);
    assertThat(outside.run("architecture", "shop").exitCode()).isZero();
    Files.move(repository, away);
    Result stale = outside.run("architecture", "shop");
    assertThat(stale.exitCode()).isZero();
    assertThat(stale.out()).contains("@shop/web");
    assertThat(stale.err()).contains("this is the last map DocGen made of it");
    assertThat(outside.run("project", "search", "stock", "--project", "shop").exitCode())
        .isEqualTo(ExitCodes.CONFLICT);
  }

  @Test
  void theSummaryNeedsTheEngineAndItsOptionsMakeSense() {
    assertThat(cli().run("architecture", "--model", "fake-model").exitCode())
        .isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("architecture", "--summary", "--dependencies").exitCode())
        .isEqualTo(ExitCodes.USAGE);
    Result noModel = cli().run("architecture", "--summary");
    assertThat(noModel.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(noModel.err()).contains("No model chosen for the analysis.");
    Result noEngine = cli().run("architecture", "--summary", "--model", "fake-model");
    assertThat(noEngine.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    assertThat(noEngine.out()).isEmpty();
  }

  @Test
  void searchPrintsThePartsWithTheirLines() {
    Result text = cli().run("project", "search", "stock", "policy");
    assertThat(text.exitCode()).as(text.err()).isZero();
    assertThat(text.out())
        .contains(
            "packages/core/src/stockPolicy.js:1-3  function stockPolicy()", "    return true;")
        .containsPattern("1 part, about \\d+ tokens");

    JsonNode json = JSON.readTree(cli().run("project", "search", "stock", "-o", "json").out());
    assertThat(json.at("/snippets/0/startLine").asInt()).isOne();

    Result secret = cli().run("project", "search", "zebracorn");
    assertThat(secret.exitCode()).isZero();
    assertThat(secret.out().strip()).isEqualTo("Nothing in the project matches.");
  }

  @Test
  void searchRefusesWhatItCannotRun() {
    assertThat(cli().run("project", "search").exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("project", "search", " ").exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("project", "search", "x".repeat(1001)).exitCode())
        .isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("project", "search", "a", "--limit", "0").exitCode())
        .isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("project", "search", "a", "--max-tokens", "1").exitCode())
        .isEqualTo(ExitCodes.USAGE);
    Result symbols = cli().run("project", "search", "...");
    assertThat(symbols.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(symbols.err()).contains("the text has no word to look for");
  }
}
