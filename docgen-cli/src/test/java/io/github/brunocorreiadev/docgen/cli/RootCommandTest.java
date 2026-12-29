package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The root command: version, help and usage errors, none of which may start the Core. */
class RootCommandTest {

  @TempDir Path workingDirectory;

  private CliRunner cli;

  @BeforeEach
  void setUp() {
    cli = new CliRunner(workingDirectory);
  }

  @Test
  void versionNamesTheApplicationTheEngineContractAndTheRuntime() {
    Result result = cli.run("--version");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out())
        .containsPattern("docgen \\d+\\.\\d+\\.\\d+")
        .contains("engine contract: v1")
        .contains("java: ");
    assertThat(result.err()).isEmpty();
  }

  @Test
  void helpListsTheGlobalOptionsAndTheExitCodes() {
    Result result = cli.run("--help");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out())
        .contains("--output", "--data-dir", "--non-interactive", "--yes", "Exit codes:", "130");
  }

  @Test
  void helpTellsANewUserWhereToStart() {
    assertThat(cli.run("--help").out().replaceAll("\\s+", " "))
        .contains("docgen init --guided", "docgen project add <path>", "docgen doctor");
  }

  @Test
  void withoutACommandTheUsageGoesToStandardErrorAsAUsageError() {
    Result result = cli.run();

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.out()).isEmpty();
    assertThat(result.err()).contains("Usage: docgen");
  }

  @Test
  void anUnknownOptionIsAUsageErrorWithAHint() {
    Result result = cli.run("--bogus");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.out()).isEmpty();
    assertThat(result.err())
        .contains("error: Unknown option: '--bogus'")
        .contains("hint: Run 'docgen --help' for the usage.");
  }

  @Test
  void aMistypedCommandSuggestsTheClosestOne() {
    Result result = cli.run("helpp");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains("Did you mean: help?");
  }

  @Test
  void jsonErrorsAreOneDocumentOnStandardError() {
    Result result = cli.run("--output", "json", "--bogus");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.out()).isEmpty();
    JsonNode error = JsonMapper.builder().build().readTree(result.err()).get("error");
    assertThat(error.get("code").asString()).isEqualTo("VALIDATION_FAILED");
    assertThat(error.get("exitCode").asInt()).isEqualTo(ExitCodes.USAGE);
    assertThat(error.get("hint").asString()).contains("--help");
  }

  @Test
  void anArgumentTheJvmCouldNotDecodeIsRefusedBeforeTheCoreOpens() {
    // "Decisão" as a JVM without a UTF-8 locale receives it.
    String damaged = "Decis\uFFFD\uFFFDo";

    Result title =
        cli.run("memory", "add", "--category", "PRINCIPLE", "--title", damaged, "--body", "x");
    Result withAnotherMistake = cli.run("-o", "json", "memory", "search", damaged, "--bogus");

    assertThat(title.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(title.err())
        .contains("error: " + UndecodedArguments.MESSAGE)
        .contains("hint: " + UndecodedArguments.HINT);
    assertThat(withAnotherMistake.exitCode()).isEqualTo(ExitCodes.USAGE);
    JsonNode error = JsonMapper.builder().build().readTree(withAnotherMistake.err()).get("error");
    assertThat(error.get("code").asString()).isEqualTo("VALIDATION_FAILED");
    assertThat(error.get("hint").asString()).isEqualTo(UndecodedArguments.HINT);
  }

  @Test
  void theOutputFormatIgnoresCase() {
    assertThat(cli.run("-o", "JSON", "--version").exitCode()).isZero();
    assertThat(cli.run("-o", "json", "--version").exitCode()).isZero();
  }

  @Test
  void anUnknownOutputFormatIsRejected() {
    Result result = cli.run("-o", "xml", "--version");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains("--output");
  }

  @Test
  void helpHasNoEscapeSequencesWhenThereIsNoTerminal() {
    Result result = cli.run("--help");

    assertThat(result.out()).doesNotContain("\u001B[");
  }

  @Test
  void helpHasNoEscapeSequencesWhenNoColorIsSet() {
    Result result = cli.terminal(true).env("NO_COLOR", "1").run("--help");

    assertThat(result.out()).doesNotContain("\u001B[");
  }
}
