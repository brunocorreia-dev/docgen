package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class TypedPathTest {

  /** What a folder typed as {@code "C:\My Projects\"} becomes on the way. */
  private static final String WITH_A_QUOTE = "C:\\My Projects\"";

  @TempDir Path workingDirectory;

  /** Every way to give a path, each without opening the Core: it is refused before that. */
  static Stream<List<String>> commands() {
    return Stream.of(
        List.of("project", "add"),
        List.of("memory", "connect"),
        List.of("memory", "add", "--category=DECISION", "--title=A title", "--body-file"),
        List.of("backup", "create", "--to"),
        List.of("backup", "restore", "a-copy", "--into"),
        List.of("doctor", "--export"),
        List.of("status", "--data-dir"));
  }

  @ParameterizedTest
  @MethodSource("commands")
  void aPathThatTheSystemDoesNotHaveIsRefusedByName(List<String> command) {
    // No system has a path with a NUL.
    CliRunner.Result refused = run(command, "no\0path");

    assertThat(refused.exitCode()).as(refused.err()).isEqualTo(ExitCodes.USAGE);
    assertThat(refused.err())
        .containsIgnoringCase("not a valid path: no")
        .doesNotContain("Exception", "backslash");
    assertThat(refused.out()).isEmpty();
  }

  @ParameterizedTest
  @MethodSource("commands")
  void aQuoteInThePathIsExplained(List<String> command) {
    assertExplained(run(command, WITH_A_QUOTE + "\0"));
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsHasNoPathWithAQuote() {
    assertThat(commands()).allSatisfy(command -> assertExplained(run(command, WITH_A_QUOTE)));
  }

  private static void assertExplained(CliRunner.Result refused) {
    assertThat(refused.exitCode()).as(refused.err()).isEqualTo(ExitCodes.USAGE);
    assertThat(refused.err()).contains(WITH_A_QUOTE, "hint: Leave out the backslash at the end");
  }

  @Test
  void aQuoteInTheNameOfAProjectIsExplainedToo() {
    assertThat(TypedPath.hint(WITH_A_QUOTE))
        .hasValueSatisfying(
            hint -> assertThat(hint).contains("Leave out the backslash at the end"));
    assertThat(TypedPath.hint("C:\\My Projects")).isEmpty();
  }

  private CliRunner.Result run(List<String> command, String path) {
    return new CliRunner(workingDirectory)
        .run(Stream.concat(command.stream(), Stream.of(path)).toArray(String[]::new));
  }
}
