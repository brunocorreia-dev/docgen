package io.github.brunocorreiadev.docgen.cli;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Runs the real command tree in memory: fixed environment, captured streams, and a Core that the
 * test chooses. By default opening the Core fails the test, which proves a command works without
 * starting Spring.
 */
final class CliRunner {

  /** What one invocation produced. */
  record Result(int exitCode, String out, String err) {}

  private final Map<String, String> environment = new HashMap<>();
  private final Path workingDirectory;
  private Prompter prompter;
  private Function<Path, CoreAccess> coreOpener =
      dataDirectory -> {
        throw new AssertionError("This command must not open the Core");
      };
  private CliContext lastContext;

  CliRunner(Path workingDirectory) {
    this.workingDirectory = workingDirectory;
  }

  CliRunner env(String name, String value) {
    environment.put(name, value);
    return this;
  }

  /** A person at a terminal who answers every question with {@code answer}. */
  CliRunner terminal(boolean answer) {
    this.prompter = question -> answer;
    return this;
  }

  /**
   * A person at a terminal who answers through {@code prompter}, which may record the questions.
   */
  CliRunner terminal(Prompter prompter) {
    this.prompter = prompter;
    return this;
  }

  CliRunner core(Function<Path, CoreAccess> coreOpener) {
    this.coreOpener = coreOpener;
    return this;
  }

  /**
   * Every invocation uses this Core, which stays open in between: one Spring start for a whole test
   * class instead of one per command. The test closes it.
   */
  CliRunner sharedCore(CoreAccess core) {
    CoreAccess stayOpen =
        new CoreAccess() {
          @Override
          public <T> T service(Class<T> type) {
            return core.service(type);
          }

          @Override
          public DataDirectory dataDirectory() {
            return core.dataDirectory();
          }

          @Override
          public void close() {
            // The test owns the Core.
          }
        };
    this.coreOpener = dataDirectory -> stayOpen;
    return this;
  }

  CliContext lastContext() {
    return lastContext;
  }

  Result run(String... args) {
    StringWriter out = new StringWriter();
    StringWriter err = new StringWriter();
    lastContext = context(new PrintWriter(out), new PrintWriter(err));
    int exitCode = Cli.run(lastContext, args);
    return new Result(exitCode, out.toString(), err.toString());
  }

  CliContext context(PrintWriter out, PrintWriter err) {
    return new CliContext(
        out,
        err,
        environment,
        workingDirectory,
        workingDirectory.resolve("home"),
        prompter,
        coreOpener);
  }
}
