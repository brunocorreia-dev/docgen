package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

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
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen analyze} before it reaches the engine: the checks that must fail fast and say what
 * to do. The analysis itself runs against the real engine in {@link DocGenCliProcessTest}; this
 * Core has no engine configured, as on a machine where DocGen was installed without it.
 */
class AnalyzeCommandTest {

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
  }

  private CliRunner cliIn(Path directory) {
    return new CliRunner(directory).sharedCore(core);
  }

  @Test
  void withoutAModelItSaysHowToChooseOne() {
    cliIn(repository).run("project", "add");

    Result result = cliIn(repository).run("analyze");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.out()).isEmpty();
    assertThat(result.err()).contains("No model chosen for the analysis.", "--model <name>");
  }

  @Test
  void anInvalidModelNameIsAUsageError() {
    cliIn(repository).run("project", "add");

    Result result = cliIn(repository).run("analyze", "--model", "bad name;rm");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains("model is not a valid model name");
  }

  @Test
  void anUnknownProjectIsNotFound() {
    Result result = cliIn(workspace).run("analyze", "nope", "--model", "fake-model");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
  }

  @Test
  void withoutAnEngineItSaysHowToGetOne() throws Exception {
    cliIn(repository).run("project", "add");

    Result text = cliIn(repository).run("analyze", "--model", "fake-model");
    Result json = cliIn(repository).run("analyze", "--model", "fake-model", "-o", "json");

    assertThat(text.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    assertThat(text.out()).isEmpty();
    assertThat(text.err()).contains("No DocGen engine is configured", "DOCGEN_ENGINE_COMMAND");
    // Nothing is announced before the check: "Analyzing..." would promise work that never starts.
    assertThat(text.err()).doesNotContain("Analyzing");
    assertThat(json.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    assertThat(JSON.readTree(json.err()).at("/error/code").asString())
        .isEqualTo("DEPENDENCY_UNAVAILABLE");
  }
}
