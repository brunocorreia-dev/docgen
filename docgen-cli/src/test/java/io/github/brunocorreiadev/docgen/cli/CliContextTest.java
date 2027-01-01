package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class CliContextTest {

  @TempDir Path workingDirectory;

  private CliContext context(CliRunner runner, String... options) {
    CliContext context =
        runner.context(new PrintWriter(new StringWriter()), new PrintWriter(new StringWriter()));
    new CommandLine(context.options()).parseArgs(options);
    return context;
  }

  @Test
  void theDataDirectoryOptionWinsOverTheEnvironment() {
    CliRunner runner = new CliRunner(workingDirectory).env(CliContext.DATA_DIR_ENV, "/from/env");

    CliContext context = context(runner, "--data-dir", "relative/data");

    assertThat(context.dataDirectory()).isEqualTo(workingDirectory.resolve("relative/data"));
  }

  @Test
  void theEnvironmentWinsOverThePlatformDefault() {
    CliRunner runner = new CliRunner(workingDirectory).env(CliContext.DATA_DIR_ENV, "data");

    assertThat(context(runner).dataDirectory()).isEqualTo(workingDirectory.resolve("data"));
  }

  @Test
  void aValueOfTheEnvironmentThatIsNoPathIsNamed() {
    // On Windows a quote is enough, and 'set NAME="value"' of cmd keeps the quotes.
    CliRunner runner = new CliRunner(workingDirectory).env(CliContext.DATA_DIR_ENV, "da\0ta");

    for (String command : new String[] {"doctor", "status", "init"}) {
      CliRunner.Result refused = runner.run(command);

      assertThat(refused.exitCode()).as(refused.err()).isEqualTo(ExitCodes.USAGE);
      assertThat(refused.err()).contains(CliContext.DATA_DIR_ENV, "without quotes");
      assertThat(refused.out()).isEmpty();
    }
  }

  @Test
  void withoutEitherTheDataDirectoryIsThePlatformDefaultUnderTheUserHome() {
    CliContext context = context(new CliRunner(workingDirectory));

    assertThat(context.dataDirectory()).startsWithRaw(workingDirectory.resolve("home"));
  }

  @Test
  void yesConfirmsWithoutAsking() {
    CliContext context = context(new CliRunner(workingDirectory).terminal(false), "--yes");

    assertThat(context.confirm("Delete?")).isTrue();
  }

  @Test
  void aConfirmationWithoutATerminalNeedsApproval() {
    CliContext context = context(new CliRunner(workingDirectory));

    assertThatThrownBy(() -> context.confirm("Start the engine?"))
        .isInstanceOfSatisfying(
            CliException.class,
            e -> {
              assertThat(e.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
              assertThat(e.getMessage()).contains("Start the engine?");
              assertThat(e.hint()).contains("--yes");
            });
  }

  @Test
  void nonInteractiveNeverAsksEvenAtATerminal() {
    CliContext context =
        context(new CliRunner(workingDirectory).terminal(true), "--non-interactive");

    assertThatThrownBy(() -> context.confirm("Start the engine?")).isInstanceOf(CliException.class);
  }

  @Test
  void theTerminalAnswerIsReturned() {
    assertThat(context(new CliRunner(workingDirectory).terminal(false)).confirm("?")).isFalse();
    assertThat(context(new CliRunner(workingDirectory).terminal(true)).confirm("?")).isTrue();
  }

  @Test
  void colorsNeedATerminalAndNoOptOut() {
    String red = "\u001B[31mx\u001B[0m";
    CliRunner terminal = new CliRunner(workingDirectory).terminal(true);

    assertThat(context(terminal).output().style(Style.RED, "x")).isEqualTo(red);
    assertThat(context(terminal, "--no-color").output().style(Style.RED, "x")).isEqualTo("x");
    assertThat(context(terminal, "-o", "json").output().style(Style.RED, "x")).isEqualTo("x");
    assertThat(context(new CliRunner(workingDirectory)).output().style(Style.RED, "x"))
        .isEqualTo("x");
    assertThat(context(terminal.env("NO_COLOR", "1")).output().style(Style.RED, "x"))
        .isEqualTo("x");
  }

  @Test
  void theCoreOpensOnceOnFirstUseAndClosesWithTheContext() {
    List<FakeCore> opened = new ArrayList<>();
    CliRunner runner =
        new CliRunner(workingDirectory)
            .core(dataDirectory -> {
              FakeCore core = new FakeCore();
              opened.add(core);
              return core;
            });
    CliContext context = context(runner, "--data-dir", "data");

    assertThat(context.coreOpened()).isFalse();
    CoreAccess first = context.core();
    assertThat(context.core()).isSameAs(first);
    context.close();
    context.close();

    assertThat(opened).hasSize(1);
    assertThat(opened.getFirst().closed).isEqualTo(1);
    assertThat(context.coreOpened()).isFalse();
  }

  private static final class FakeCore implements CoreAccess {
    int closed;

    @Override
    public <T> T service(Class<T> type) {
      throw new UnsupportedOperationException();
    }

    @Override
    public DataDirectory dataDirectory() {
      throw new UnsupportedOperationException();
    }

    @Override
    public void close() {
      closed++;
    }
  }
}
