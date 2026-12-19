package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs {@code docgen} as a separate JVM, the way a script does: the exit code reaches the shell and
 * standard output carries nothing but the result. Logback's fallback configuration would print on
 * standard output, so this is the test that catches a logging regression.
 */
class DocGenCliProcessTest {

  @TempDir Path dataDirectory;

  record Run(int exitCode, String out, String err) {}

  private Run docgen(String... args) throws IOException, InterruptedException {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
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
    assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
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
}
