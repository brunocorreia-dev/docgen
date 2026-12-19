package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen init} and {@code docgen status}, each invocation opening and closing the real Core
 * as the installed command does. No engine is configured here: the engine and model provider with a
 * real engine are covered by {@link DocGenCliProcessTest}.
 */
class InitAndStatusCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path workingDirectory;

  private CliRunner cli() {
    return new CliRunner(workingDirectory).core(InProcessCore::open);
  }

  @Test
  void initCreatesTheDataDirectoryOnceAndThenOnlyReports() throws Exception {
    Path data = workingDirectory.resolve("data");

    Result first = cli().run("init", "--data-dir", data.toString(), "-o", "json");
    Result second = cli().run("init", "--data-dir", data.toString(), "-o", "json");

    assertThat(first.exitCode()).isZero();
    assertThat(JSON.readTree(first.out()).get("created").asBoolean()).isTrue();
    assertThat(JSON.readTree(second.out()).get("created").asBoolean()).isFalse();
    assertThat(data.resolve("database")).isDirectory();
    assertThat(data.resolve("keys")).isDirectory();
    JsonNode report = JSON.readTree(second.out());
    assertThat(report.get("dataDirectory").asString()).isEqualTo(data.toString());
    assertThat(report.get("keyProtection").asString()).isNotBlank();
    assertThat(report.at("/status/components").findValuesAsString("name"))
        .containsExactly("database", "keyVault", "engine", "modelProvider", "memory");
  }

  @Test
  void initInTextSaysWhereDataLivesAndWhatToDoNext() {
    Result result = cli().run("init", "--data-dir", "data");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out())
        .contains("DocGen is ready in", "Database:", "Key:", "Log:", "docgen project add");
    // Relative --data-dir values resolve against the working directory.
    assertThat(workingDirectory.resolve("data")).isDirectory();
  }

  @Test
  void initReadsTheDataDirectoryFromTheEnvironment() {
    Path data = workingDirectory.resolve("from-env");

    Result result = cli().env(CliContext.DATA_DIR_ENV, data.toString()).run("init", "-o", "json");

    assertThat(result.exitCode()).isZero();
    assertThat(JSON.readTree(result.out()).get("dataDirectory").asString())
        .isEqualTo(data.toString());
  }

  @Test
  void statusMatchesTheApiSchemaAndExitsZeroWhenTheCoreWorks() throws Exception {
    Path data = workingDirectory.resolve("data");
    Files.createDirectories(workingDirectory.resolve("repo"));
    cli().run("project", "add", "repo", "--data-dir", data.toString());

    Result result = cli().run("status", "--data-dir", data.toString(), "-o", "json");

    assertThat(result.exitCode()).isZero();
    JsonNode status = JSON.readTree(result.out());
    assertThat(status.propertyNames())
        .containsExactly("overall", "components", "projects", "activeTasks", "checkedAt");
    assertThat(status.get("overall").asString()).isIn("UP", "DEGRADED");
    assertThat(status.get("projects").asLong()).isEqualTo(1);
    assertThat(status.get("activeTasks").asLong()).isZero();
    JsonNode engine = status.get("components").get(2);
    assertThat(engine.get("name").asString()).isEqualTo("engine");
    assertThat(engine.get("state").asString()).isEqualTo("DISABLED");
  }

  @Test
  void statusInTextShowsEveryComponent() {
    Result result = cli().run("status", "--data-dir", "data", "--no-color");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out())
        .contains("DocGen:", "COMPONENT", "database", "keyVault", "memory", "Projects:")
        .doesNotContain("\u001B[");
  }

  @Test
  void aSecondCommandOnABusyDataDirectoryExitsWithConflict() {
    Path data = workingDirectory.resolve("data");
    try (InProcessCore holder = InProcessCore.open(data)) {
      Result result = cli().run("status", "--data-dir", data.toString(), "-o", "json");

      assertThat(result.exitCode()).isEqualTo(ExitCodes.CONFLICT);
      assertThat(JSON.readTree(result.err()).at("/error/code").asString())
          .isEqualTo("INSTANCE_BUSY");
    }
  }
}
