package io.github.brunocorreiadev.docgen.cli;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectoryResolver;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Everything one {@code docgen} invocation shares: the streams, the environment, the global options
 * and the Core, which is opened on first use and closed when the invocation ends.
 *
 * <p>Built once by {@link DocGenCli} for the real process and by tests with in-memory streams, a
 * fixed environment and, for unit tests, a fake Core.
 */
public final class CliContext implements AutoCloseable {

  /** Environment variable with the data directory, for scripts that cannot pass options. */
  public static final String DATA_DIR_ENV = "DOCGEN_DATA_DIR";

  private final PrintWriter out;
  private final PrintWriter err;
  private final Map<String, String> environment;
  private final Path workingDirectory;
  private final Path userHome;
  private final Prompter prompter;
  private final Function<Path, CoreAccess> coreOpener;
  private final GlobalOptions options = new GlobalOptions();
  private CoreAccess core;
  private Output output;

  /**
   * @param prompter the terminal, or null when there is none (scripts, pipes, CI)
   * @param coreOpener starts the Core on a data directory; {@link InProcessCore#open} in production
   */
  public CliContext(
      PrintWriter out,
      PrintWriter err,
      Map<String, String> environment,
      Path workingDirectory,
      Path userHome,
      Prompter prompter,
      Function<Path, CoreAccess> coreOpener) {
    this.out = Objects.requireNonNull(out, "out");
    this.err = Objects.requireNonNull(err, "err");
    this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
    this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
    this.userHome = Objects.requireNonNull(userHome, "userHome");
    this.prompter = prompter;
    this.coreOpener = Objects.requireNonNull(coreOpener, "coreOpener");
  }

  /** The context of the running JVM: real streams, environment, console and Core. */
  public static CliContext system(PrintWriter out, PrintWriter err) {
    return new CliContext(
        out,
        err,
        System.getenv(),
        Path.of(""),
        Path.of(System.getProperty("user.home")),
        Prompter.system(),
        InProcessCore::open);
  }

  public GlobalOptions options() {
    return options;
  }

  /**
   * Standard output, for Picocli's help and version text. Commands write through {@link #output}.
   */
  PrintWriter out() {
    return out;
  }

  /** Standard error, for Picocli's usage messages. */
  PrintWriter err() {
    return err;
  }

  /**
   * Whether a person is at a terminal. Questions and colors both need one; in Java 21 {@link
   * System#console()} is null as soon as input or output is redirected.
   */
  public boolean interactive() {
    return prompter != null;
  }

  /** Writes results and errors in the format the options ask for. */
  public synchronized Output output() {
    if (output == null) {
      output = new Output(out, err, options.json(), colorEnabled());
    }
    return output;
  }

  public Map<String, String> environment() {
    return environment;
  }

  /** Absolute directory the command was started from; relative paths resolve against it. */
  public Path workingDirectory() {
    return workingDirectory;
  }

  /** Resolves a path typed by the user against the working directory. */
  public Path resolve(Path path) {
    return workingDirectory.resolve(path).normalize();
  }

  /**
   * The data directory: {@code --data-dir}, then {@value #DATA_DIR_ENV}, then the platform default
   * (the same place the desktop application uses).
   */
  public Path dataDirectory() {
    if (options.dataDirectory() != null) {
      return resolve(options.dataDirectory());
    }
    String fromEnvironment = environment.get(DATA_DIR_ENV);
    if (fromEnvironment != null && !fromEnvironment.isBlank()) {
      return resolve(Path.of(fromEnvironment));
    }
    return new DataDirectoryResolver(
            OperatingSystem.current(),
            environment,
            userHome,
            System.getProperty(DataDirectoryResolver.OVERRIDE_PROPERTY))
        .resolve();
  }

  /** Opens the Core on first use; later calls return the same instance. */
  public synchronized CoreAccess core() {
    if (core == null) {
      core = coreOpener.apply(dataDirectory());
    }
    return core;
  }

  /** Whether the Core was opened by this invocation (for status reporting and cleanup). */
  public synchronized boolean coreOpened() {
    return core != null;
  }

  /**
   * Asks for a confirmation, honouring {@code --yes} and {@code --non-interactive}.
   *
   * @throws CliException with {@link ExitCodes#APPROVAL_REQUIRED} when nobody can answer
   */
  public boolean confirm(String question) {
    if (options.yes()) {
      return true;
    }
    if (options.nonInteractive() || prompter == null) {
      throw new CliException(
          ExitCodes.APPROVAL_REQUIRED,
          "APPROVAL_REQUIRED",
          "This command needs a confirmation: " + question,
          "Run it in a terminal, or add --yes to confirm in advance.");
    }
    return prompter.confirm(question);
  }

  /**
   * Colors only on a terminal, and only when allowed by the options and the NO_COLOR convention
   * (no-color.org): output piped to a file or another program never carries escape sequences.
   */
  private boolean colorEnabled() {
    return interactive() && !options.noColor() && !options.json() && !noColorRequested();
  }

  /** The NO_COLOR convention: any non-empty value turns colors off. */
  boolean noColorRequested() {
    String noColor = environment.get("NO_COLOR");
    return noColor != null && !noColor.isEmpty();
  }

  /** Stops the Core if this invocation opened it. Safe to call twice. */
  @Override
  public synchronized void close() {
    if (core != null) {
      try {
        core.close();
      } finally {
        core = null;
      }
    }
    out.flush();
    err.flush();
  }
}
