package io.github.brunocorreiadev.docgen.cli;

import java.nio.file.Path;
import picocli.CommandLine.Option;
import picocli.CommandLine.ScopeType;

/**
 * Options every command accepts, before or after the subcommand name.
 *
 * <p>One instance per invocation: {@link CliFactory} hands the same object to Picocli, and the
 * inherited options copied to subcommands keep writing into it, so commands read the options from
 * {@link CliContext#options()} instead of walking up the command tree.
 */
public final class GlobalOptions {

  /** Format of standard output. Errors follow it too, on standard error. */
  public enum OutputFormat {
    TEXT,
    JSON;

    /** Lower case in the help text; Picocli parses either case (see Cli). */
    @Override
    public String toString() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }

  @Option(
      names = {"-o", "--output"},
      scope = ScopeType.INHERIT,
      paramLabel = "<format>",
      description = "Output format: ${COMPLETION-CANDIDATES} (default: text).")
  private OutputFormat output = OutputFormat.TEXT;

  @Option(
      names = "--no-color",
      scope = ScopeType.INHERIT,
      description = "Plain text without colors (also when NO_COLOR is set).")
  private boolean noColor;

  @Option(
      names = {"-y", "--yes"},
      scope = ScopeType.INHERIT,
      description = "Answer yes to confirmations. Never skips the approval of a plan.")
  private boolean yes;

  @Option(
      names = "--non-interactive",
      scope = ScopeType.INHERIT,
      description =
          "Never ask questions; a command that needs a confirmation exits with code 6 instead.")
  private boolean nonInteractive;

  @Option(
      names = "--data-dir",
      scope = ScopeType.INHERIT,
      paramLabel = "<path>",
      description = "Data directory to use instead of the default (also DOCGEN_DATA_DIR).")
  private Path dataDirectory;

  @Option(
      names = "--debug",
      scope = ScopeType.INHERIT,
      description = "Print the stack trace of unexpected errors on standard error.")
  private boolean debug;

  public OutputFormat output() {
    return output;
  }

  public boolean json() {
    return output == OutputFormat.JSON;
  }

  public boolean noColor() {
    return noColor;
  }

  public boolean yes() {
    return yes;
  }

  public boolean nonInteractive() {
    return nonInteractive;
  }

  /** The {@code --data-dir} value, or null when not given. */
  public Path dataDirectory() {
    return dataDirectory;
  }

  public boolean debug() {
    return debug;
  }
}
