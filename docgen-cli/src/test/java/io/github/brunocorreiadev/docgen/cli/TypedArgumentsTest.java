package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class TypedArgumentsTest {

  private static final String PROGRAM = "\"C:\\Users\\Ana Lúcia\\DocGen-App\\bin\\docgen.exe\"";

  /** On Windows the function of the system, which the launcher uses too. */
  private static final Function<String, List<String>> SPLIT =
      OperatingSystem.current() == OperatingSystem.WINDOWS
          ? new WindowsProcesses()::split
          : TypedArgumentsTest::splitAsDocumented;

  static Stream<List<String>> typed() {
    return Stream.of(
        List.of(),
        List.of("--version"),
        List.of("plan", "Mude o título para \"Minha horta\" na página inicial"),
        List.of("plan", "\"dark mode\"", "--project", "site"),
        List.of("project", "command", "add", "test", "--", "mvn", "-Dgroups=\"a b\"", "test"),
        List.of("project", "add", "C:\\Meus Projetos\\", "--name", "horta"),
        List.of("memory", "add", "--title", "", "--body", "x"),
        List.of("project", "summary", "R&D \"50%\" %PATH% ^ <a|b>"),
        List.of("plan", "ends with a quote\"", "a\\\"b", "\\\\server\\share\\", "tab\there"),
        List.of("project", "add", "D:\\プロジェクト", "--name", "日本 \uD83C\uDF31"));
  }

  @ParameterizedTest
  @MethodSource("typed")
  void readsWhatWasTypedFromTheFirstProcess(List<String> typed) {
    String first = PROGRAM + quoted(typed);
    String second = TypedArguments.asTheLauncherWrites(typed);

    assertThat(TypedArguments.typed(second, Optional.of(first), SPLIT)).isEqualTo(typed);
  }

  @Test
  void theLauncherReallyLosesThem() {
    List<String> typed = List.of("plan", "add \"dark mode\" now", "", "C:\\a b\\", "--name", "x");

    List<String> arrived = SPLIT.apply(TypedArguments.asTheLauncherWrites(typed));

    assertThat(arrived.subList(1, arrived.size()))
        .containsExactly("plan", "add dark", "mode now", "C:\\a b\" --name x");
  }

  @ParameterizedTest
  @MethodSource("typed")
  void withoutASecondProcessItsOwnLineIsEnough(List<String> typed) {
    String own = PROGRAM + quoted(typed);

    assertThat(TypedArguments.typed(own, Optional.empty(), SPLIT)).isEqualTo(typed);
  }

  /** A command that DocGen runs can be DocGen: its parent has the same program, not its line. */
  @Test
  void neverTakesTheArgumentsOfAnotherRun() {
    String own = PROGRAM + quoted(List.of("project", "list"));
    String parent = PROGRAM + quoted(List.of("execute", "0123abcd"));

    assertThat(TypedArguments.typed(own, Optional.of(parent), SPLIT))
        .containsExactly("project", "list");
  }

  @Test
  void onlyTheLaunchersOfTheWindowsPackageAreAsked() {
    String[] received = {"plan", "say hello"};

    assertThat(TypedArguments.of(received)).isSameAs(received);
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void readsTheCommandLineOfAProcess() throws Exception {
    List<String> arguments = List.of("a \"b c\" d", "D:\\プロジェクト\\", "é 日本");
    List<String> command = new ArrayList<>();
    command.add(ProcessHandle.current().info().command().orElseThrow());
    command.addAll(List.of("-cp", System.getProperty("java.class.path"), Waiting.class.getName()));
    // ProcessBuilder does not protect a quote in an argument, so this one is written by hand.
    arguments.forEach(argument -> command.add(quoted(List.of(argument)).strip()));
    Process process = new ProcessBuilder(command).start();
    try {
      List<String> line =
          SPLIT.apply(new WindowsProcesses().commandLine(process.pid()).orElseThrow());

      assertThat(line).endsWith(arguments.toArray(String[]::new));
      assertThat(new WindowsProcesses().commandLine(ProcessHandle.current().pid())).isPresent();
      assertThat(new WindowsProcesses().commandLine(0)).isEmpty();
    } finally {
      process.getOutputStream().close();
      process.waitFor();
    }
  }

  /** The stand-in that these tests use on Linux and macOS splits as Windows does. */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void theDocumentedRulesAreTheOnesOfTheSystem() {
    Random random = new Random(20261229);
    String characters = "ab\\\\\"\" \té";
    for (int i = 0; i < 20_000; i++) {
      StringBuilder line = new StringBuilder("docgen ");
      int length = random.nextInt(14);
      for (int j = 0; j < length; j++) {
        line.append(characters.charAt(random.nextInt(characters.length())));
      }
      assertThat(splitAsDocumented(line.toString()))
          .as(line.toString())
          .isEqualTo(SPLIT.apply(line.toString()));
    }
  }

  /** A program that ends when its standard input does. */
  static final class Waiting {
    private Waiting() {}

    public static void main(String[] args) throws Exception {
      while (System.in.read() >= 0) {
        // Nothing to do: the test reads the command line meanwhile.
      }
    }
  }

  /** A command line as PowerShell 7 and Git Bash write it. */
  private static String quoted(List<String> arguments) {
    StringBuilder line = new StringBuilder();
    for (String argument : arguments) {
      line.append(" \"");
      int backslashes = 0;
      for (char c : argument.toCharArray()) {
        if (c == '\\') {
          backslashes++;
          continue;
        }
        line.repeat("\\", c == '"' ? 2 * backslashes + 1 : backslashes).append(c);
        backslashes = 0;
      }
      line.repeat("\\", 2 * backslashes).append('"');
    }
    return line.toString();
  }

  /** The rules of {@code CommandLineToArgvW}. */
  private static List<String> splitAsDocumented(String line) {
    List<String> arguments = new ArrayList<>();
    int at;
    if (line.startsWith("\"")) {
      int end = line.indexOf('"', 1);
      arguments.add(line.substring(1, end));
      at = end + 1;
    } else {
      int end = 0;
      while (end < line.length() && line.charAt(end) > ' ') {
        end++;
      }
      arguments.add(line.substring(0, end));
      at = end;
    }
    while (true) {
      while (at < line.length() && (line.charAt(at) == ' ' || line.charAt(at) == '\t')) {
        at++;
      }
      if (at >= line.length()) {
        return arguments;
      }
      StringBuilder argument = new StringBuilder();
      int quotes = 0;
      while (at < line.length()) {
        char c = line.charAt(at);
        if ((c == ' ' || c == '\t') && quotes == 0) {
          break;
        }
        int backslashes = 0;
        while (at < line.length() && line.charAt(at) == '\\') {
          backslashes++;
          at++;
        }
        if (at < line.length() && line.charAt(at) == '"') {
          argument.repeat("\\", backslashes / 2);
          if (backslashes % 2 == 0) {
            quotes++;
          } else {
            argument.append('"');
          }
          at++;
          while (at < line.length() && line.charAt(at) == '"') {
            quotes++;
            if (quotes == 3) {
              argument.append('"');
              quotes = 0;
            }
            at++;
          }
          if (quotes == 2) {
            quotes = 0;
          }
        } else if (backslashes > 0) {
          argument.repeat("\\", backslashes);
        } else {
          argument.append(c);
          at++;
        }
      }
      arguments.add(argument.toString());
    }
  }
}
