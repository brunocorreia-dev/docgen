package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import picocli.CommandLine.MissingParameterException;

/**
 * Every command that the guides tell the user to type is one that the command line accepts: its
 * name, its options and how many parameters it takes. Nothing runs here.
 */
class GuideCommandsTest {

  private static final Path REPOSITORY = Path.of("").toAbsolutePath().getParent();

  /** A command in the middle of a sentence or of a table. */
  private static final Pattern INLINE = Pattern.compile("(?<!`)`docgen ([^`]+)`(?!`)");

  /** What the user puts in: {@code <tarefa>} is a text, and {@code <número>} a number. */
  private static final Pattern PLACEHOLDER = Pattern.compile("<[^<>]+>");

  /** A part of a command: a quoted text belongs to it. */
  private static final Pattern PART = Pattern.compile("(?:[^\\s\"]|\"[^\"]*\")+");

  /** What PowerShell replaces before the command line sees it: {@code $env:LOCALAPPDATA}. */
  private static final Pattern VARIABLE = Pattern.compile("\\$env:\\w+");

  /** What a synopsis has and a command does not: an optional part, a choice, a cut. */
  private static final Pattern SYNOPSIS =
      Pattern.compile("[\\[\\]{}…]|\\.\\.\\.|\\s\\|\\s|\\w\\|\\w");

  @TempDir Path temp;

  record Shown(Path guide, int line, String command, boolean whole) {
    @Override
    public String toString() {
      return guide.getFileName() + ":" + line + " docgen " + command;
    }
  }

  static Stream<Shown> shown() throws IOException {
    List<Path> guides = new ArrayList<>();
    guides.add(REPOSITORY.resolve("README.md"));
    guides.add(REPOSITORY.resolve("README.pt-BR.md"));
    guides.add(REPOSITORY.resolve("docs/cli/README.md"));
    guides.add(REPOSITORY.resolve("infrastructure/packaging/kit/README-FIRST.md"));
    for (String folder : List.of("docs/usuario", "docs/releases")) {
      try (Stream<Path> pages = Files.list(REPOSITORY.resolve(folder))) {
        pages.filter(file -> file.toString().endsWith(".md")).sorted().forEach(guides::add);
      }
    }
    return guides.stream().flatMap(GuideCommandsTest::shownIn);
  }

  private static Stream<Shown> shownIn(Path guide) {
    List<String> lines;
    try {
      lines = Files.readAllLines(guide);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<Shown> shown = new ArrayList<>();
    boolean code = false;
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i).strip();
      if (line.startsWith("```")) {
        code = !code;
      } else if (code && line.startsWith("docgen ")) {
        shown.add(new Shown(guide, i + 1, line.substring("docgen ".length()), true));
      } else if (!code) {
        Matcher inline = INLINE.matcher(line);
        while (inline.find()) {
          shown.add(new Shown(guide, i + 1, inline.group(1), false));
        }
      }
    }
    return shown.stream().filter(command -> !SYNOPSIS.matcher(command.command()).find());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("shown")
  void theCommandLineAcceptsIt(Shown shown) {
    CliRunner cli = new CliRunner(temp);
    cli.run("--version");
    List<String> parts = new ArrayList<>();
    String command = VARIABLE.matcher(shown.command()).replaceAll("folder");
    Matcher part = PART.matcher(PLACEHOLDER.matcher(command).replaceAll("1"));
    while (part.find() && !part.group().equals("#")) {
      parts.add(part.group().replace("\"", ""));
    }

    assertThatCode(
            () -> {
              try {
                Cli.commandLine(cli.lastContext()).parseArgs(parts.toArray(String[]::new));
              } catch (MissingParameterException e) {
                // A sentence names a command without what it needs; a block shows it whole.
                if (shown.whole()) {
                  throw e;
                }
              }
            })
        .doesNotThrowAnyException();
  }

  @Test
  void findsTheCommandsOfTheGuides() throws IOException {
    assertThat(shown())
        .extracting(Shown::command)
        .contains("doctor", "init --guided", "serve --stop", "plan approve <tarefa>")
        .hasSizeGreaterThan(100);
  }
}
