package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs {@code docgen} as a separate JVM, the way a script does: the exit code reaches the shell and
 * standard output carries nothing but the result. Logback's fallback configuration would print on
 * standard output, so this is the test that catches a logging regression.
 */
class DocGenCliProcessTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path dataDirectory;

  record Run(int exitCode, String out, String err) {}

  private Run docgen(String... args) throws IOException, InterruptedException {
    return docgen(List.of(), args);
  }

  /** Runs docgen with JVM options, such as system properties that configure the Core. */
  private Run docgen(List<String> jvmOptions, String... args)
      throws IOException, InterruptedException {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.addAll(jvmOptions);
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(DocGenCli.class.getName());
    command.addAll(List.of(args));
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.environment().put(CliContext.DATA_DIR_ENV, dataDirectory.toString());
    Process process = builder.start();
    process.getOutputStream().close();
    // Small outputs: reading one stream after the other cannot fill a pipe buffer.
    String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    String err = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
    assertThat(process.waitFor(120, TimeUnit.SECONDS)).isTrue();
    return new Run(process.exitValue(), out, withoutJvmNotices(err));
  }

  /** The JVM itself reports JAVA_TOOL_OPTIONS on standard error; that is not DocGen output. */
  private static String withoutJvmNotices(String err) {
    return String.join("\n", err.lines().filter(line -> !line.startsWith("Picked up ")).toList());
  }

  @Test
  void versionPrintsOnlyTheVersionAndExitsZero() throws Exception {
    Run run = docgen("--version");

    assertThat(run.exitCode()).isZero();
    assertThat(run.out().lines().toList())
        .hasSize(3)
        .first()
        .asString()
        .matches("docgen \\d+\\.\\d+\\.\\d+.*");
    assertThat(run.err()).isEmpty();
  }

  @Test
  void aUsageErrorReachesTheShellAsExitCodeTwo() throws Exception {
    Run run = docgen("--output", "json", "--bogus");

    assertThat(run.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(run.out()).isEmpty();
    assertThat(JsonMapper.builder().build().readTree(run.err()).at("/error/code").asString())
        .isEqualTo("VALIDATION_FAILED");
  }

  @Test
  void aCommandThatOpensTheCorePrintsOnlyItsJsonOnStandardOutput() throws Exception {
    Run run = docgen("project", "list", "--output", "json");

    // Spring, Flyway and Hikari log while the Core starts; none of it may reach standard output,
    // or a script reading the JSON breaks. The log file gets it instead.
    assertThat(run.exitCode()).isZero();
    assertThat(run.err()).isEmpty();
    JsonNode page = JSON.readTree(run.out());
    assertThat(page.get("items")).isEmpty();
    assertThat(dataDirectory.resolve("logs").resolve("docgen.log")).isNotEmptyFile();
  }

  @Test
  void statusStartsTheRealEngineAndChecksTheModelProviderThroughIt() throws Exception {
    Path python = enginePython();
    // The engine's fake provider answers like Ollama without one: the whole path is real except
    // the model. The command list uses Spring's comma-separated form of docgen.engine.command.
    String engineCommand =
        String.join(",", python.toString(), "-m", "docgen_ai", "--fake-provider");

    Run run = docgen(List.of("-Ddocgen.engine.command=" + engineCommand), "status", "-o", "json");

    assertThat(run.err()).isEmpty();
    JsonNode status = JSON.readTree(run.out());
    assertThat(component(status, "engine").get("state").asString()).isEqualTo("UP");
    assertThat(component(status, "modelProvider").get("state").asString()).isEqualTo("UP");
    assertThat(run.exitCode()).isZero();
  }

  private static JsonNode component(JsonNode status, String name) {
    for (JsonNode component : status.get("components")) {
      if (component.get("name").asString().equals(name)) {
        return component;
      }
    }
    throw new AssertionError("no component " + name + " in " + status);
  }

  /**
   * The Python of {@code docgen-ai/.venv}. Skipped without it, unless CI requires the engine (the
   * same rule as the backend's engine tests).
   */
  private static Path enginePython() {
    Path venv = Path.of("").toAbsolutePath().getParent().resolve("docgen-ai").resolve(".venv");
    Path python =
        Files.isDirectory(venv.resolve("Scripts"))
            ? venv.resolve("Scripts").resolve("python.exe")
            : venv.resolve("bin").resolve("python");
    if (!Files.isRegularFile(python)) {
      String reason = "no engine environment at " + venv + " (run: cd docgen-ai && uv sync)";
      if ("true".equals(System.getenv("DOCGEN_REQUIRE_ENGINE"))) {
        fail(reason);
      }
      assumeTrue(false, reason);
    }
    return python;
  }
}
