package io.github.brunocorreiadev.docgen.cli;

import java.nio.file.Path;
import java.util.Arrays;
import picocli.CommandLine;
import picocli.CommandLine.Help;
import picocli.CommandLine.Help.Ansi;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.ParseResult;
import picocli.CommandLine.RunLast;

/**
 * Builds the command tree for one invocation and runs it.
 *
 * <p>Kept apart from {@link DocGenCli#main} so tests run the real tree with in-memory streams and a
 * fake Core, and get the exit code back instead of a {@code System.exit}.
 */
public final class Cli {

  private Cli() {}

  /**
   * Runs one invocation and closes the context (and the Core, if a command opened it). The context
   * is marked finished only after the Core is closed, so a Ctrl+C arriving meanwhile waits for that
   * close instead of racing it.
   */
  public static int run(CliContext context, String... args) {
    try (context) {
      return commandLine(context, args).execute(args);
    } finally {
      context.finish();
    }
  }

  static CommandLine commandLine(CliContext context, String... args) {
    ErrorReporter reporter = new ErrorReporter(context);
    // These setters reach the subcommands that exist when they are called: the tree is complete
    // here because every subcommand is declared on RootCommand.
    return new CommandLine(RootCommand.class, new CliFactory(context))
        .setOut(context.out())
        .setErr(context.err())
        .setColorScheme(Help.defaultColorScheme(ansi(context, args)))
        .setExecutionStrategy(Cli::runReadable)
        .setExecutionExceptionHandler(reporter)
        .setParameterExceptionHandler(reporter)
        .registerConverter(Path.class, new TypedPath())
        // "-o json" and "-o JSON" both work; abbreviations stay off so scripts keep working when
        // a later option shares a prefix.
        .setCaseInsensitiveEnumValuesAllowed(true)
        // Picocli would replace "@file" with what the file holds. In 'project command add' that
        // would declare another command than the one typed, and say nothing.
        .setExpandAtFiles(false)
        .setAbbreviatedOptionsAllowed(false)
        .setAbbreviatedSubcommandsAllowed(false);
  }

  /** Runs the command, unless an argument arrived damaged: it would be stored or searched so. */
  private static int runReadable(ParseResult parsed) {
    if (UndecodedArguments.in(parsed.originalArgs())) {
      throw new ParameterException(parsed.commandSpec().commandLine(), UndecodedArguments.MESSAGE);
    }
    return new RunLast().execute(parsed);
  }

  /**
   * Colors for Picocli's own help text. Decided before parsing, because the color scheme is set
   * when the tree is built, so {@code --no-color} is looked for in the raw arguments.
   */
  private static Ansi ansi(CliContext context, String... args) {
    boolean refused =
        !context.interactive()
            || context.noColorRequested()
            || Arrays.asList(args).contains("--no-color");
    return refused ? Ansi.OFF : Ansi.AUTO;
  }
}
