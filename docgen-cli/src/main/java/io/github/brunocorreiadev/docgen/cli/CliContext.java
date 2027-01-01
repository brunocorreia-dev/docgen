package io.github.brunocorreiadev.docgen.cli;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectoryResolver;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import io.github.brunocorreiadev.docgen.cli.core.LocalGateway;
import io.github.brunocorreiadev.docgen.cli.core.RemoteGateway;
import io.github.brunocorreiadev.docgen.cli.core.ServerLocator;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.io.PrintWriter;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Everything one {@code docgen} invocation shares: the streams, the environment, the global options
 * and the Core, which is opened on first use and closed when the invocation ends.
 *
 * <p>Built once by {@link DocGenCli} for the real process and by tests with in-memory streams, a
 * fixed environment and, for unit tests, a fake Core.
 *
 * <p>It also carries the safe cancellation of B2-T10. Ctrl+C makes the JVM run its shutdown hooks
 * and then exit with 130; the hook of {@link DocGenCli} calls {@link #interrupt(Duration)}, which
 * asks the running step to stop (a command registers how with {@link #onInterrupt(Runnable)}),
 * waits a bounded time for the command to report it and close the Core, and closes the Core itself
 * when the command is stuck. The Core must never be left to the JVM's halt: the database file and
 * the engine process need an orderly stop.
 */
public final class CliContext implements AutoCloseable {

  /** Environment variable with the data directory, for scripts that cannot pass options. */
  public static final String DATA_DIR_ENV = "DOCGEN_DATA_DIR";

  /** How long {@link #interrupt} waits for the command to report, once the Core is closed. */
  private static final Duration REPORT_WAIT = Duration.ofSeconds(2);

  private static final Logger log = LoggerFactory.getLogger(CliContext.class);

  private final PrintWriter out;
  private final PrintWriter err;
  private final Map<String, String> environment;
  private final Path workingDirectory;
  private final Path userHome;
  private final Prompter prompter;
  private final Function<Path, CoreAccess> coreOpener;
  private final Function<Path, Optional<RemoteGateway>> serverConnector;
  private final GlobalOptions options = new GlobalOptions();
  private final Object outputLock = new Object();
  private CoreAccess core;
  private boolean coreFailed;
  private Gateway gateway;
  private boolean closed;
  private Output output;
  private boolean asciiJson;

  // Cancellation state, shared with the shutdown hook's thread.
  private final List<Runnable> interruptActions = new CopyOnWriteArrayList<>();
  private final CountDownLatch finished = new CountDownLatch(1);
  private final AtomicBoolean cancellationReported = new AtomicBoolean();
  private volatile boolean interrupted;
  private volatile boolean asking;
  private volatile String interruptNotice = "Cancelling...";
  private volatile InterruptReport interruptReport =
      new InterruptReport("The operation was cancelled.", null);

  private record InterruptReport(String message, String hint) {}

  /**
   * A context that finds a running server with {@link ServerLocator#connect}.
   *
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
    this(
        out,
        err,
        environment,
        workingDirectory,
        userHome,
        prompter,
        coreOpener,
        ServerLocator::connect);
  }

  /**
   * @param serverConnector a gateway to the server of a data directory, or empty to run the Core in
   *     this process
   */
  public CliContext(
      PrintWriter out,
      PrintWriter err,
      Map<String, String> environment,
      Path workingDirectory,
      Path userHome,
      Prompter prompter,
      Function<Path, CoreAccess> coreOpener,
      Function<Path, Optional<RemoteGateway>> serverConnector) {
    this.out = Objects.requireNonNull(out, "out");
    this.err = Objects.requireNonNull(err, "err");
    this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
    this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
    this.userHome = Objects.requireNonNull(userHome, "userHome");
    this.prompter = prompter;
    this.coreOpener = Objects.requireNonNull(coreOpener, "coreOpener");
    this.serverConnector = Objects.requireNonNull(serverConnector, "serverConnector");
  }

  /**
   * The context of the running JVM: real streams, environment, console and Core.
   *
   * @param asciiJson whether the streams cannot carry all of Unicode (see {@link Output})
   */
  public static CliContext system(PrintWriter out, PrintWriter err, boolean asciiJson) {
    CliContext context =
        new CliContext(
            out,
            err,
            System.getenv(),
            Path.of(""),
            Path.of(System.getProperty("user.home")),
            Prompter.system(),
            InProcessCore::open);
    context.asciiJson = asciiJson;
    return context;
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

  /**
   * Writes results and errors in the format the options ask for.
   *
   * <p>Guarded by its own lock, not the context's: the shutdown hook writes through it while the
   * command thread may hold the context's lock for seconds, opening the Core.
   */
  public Output output() {
    synchronized (outputLock) {
      if (output == null) {
        output = new Output(out, err, options.json(), colorEnabled(), asciiJson);
      }
      return output;
    }
  }

  public Map<String, String> environment() {
    return environment;
  }

  /** Absolute directory the command was started from; relative paths resolve against it. */
  public Path workingDirectory() {
    return workingDirectory;
  }

  public Path userHome() {
    return userHome;
  }

  /** Resolves a path typed by the user against the working directory. */
  public Path resolve(Path path) {
    return workingDirectory.resolve(path).normalize();
  }

  /**
   * The same for a text that may not be a path at all.
   *
   * @throws CliException VALIDATION_FAILED when the system has no such path
   */
  public Path resolve(String typed) {
    try {
      return resolve(Path.of(typed));
    } catch (InvalidPathException e) {
      throw CliException.usage("Not a valid path: " + typed, TypedPath.hint(typed).orElse(null));
    }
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
      try {
        return resolve(Path.of(fromEnvironment));
      } catch (InvalidPathException e) {
        throw CliException.usage(
            DATA_DIR_ENV + " is not a valid path: " + fromEnvironment,
            "Set it to the path of a folder, without quotes, or remove it.");
      }
    }
    return new DataDirectoryResolver(
            OperatingSystem.current(),
            environment,
            userHome,
            System.getProperty(DataDirectoryResolver.OVERRIDE_PROPERTY))
        .resolve();
  }

  /**
   * Opens the Core on first use; later calls return the same instance.
   *
   * @throws CliException with {@link ExitCodes#INTERRUPTED} after Ctrl+C: no Core is opened then,
   *     and one that finished opening after it is closed at once
   */
  public synchronized CoreAccess core() {
    return core(coreOpener);
  }

  /**
   * Opens the Core with {@code opener} on first use, for {@code docgen serve}, which starts it as a
   * server; later calls, with any opener, return the same instance. The Core is closed with the
   * invocation and by Ctrl+C like the one of {@link #core()}.
   */
  public synchronized CoreAccess core(Function<Path, ? extends CoreAccess> opener) {
    Objects.requireNonNull(opener, "opener");
    if (interrupted) {
      throw cancelled();
    }
    if (closed) {
      throw new IllegalStateException("This invocation is over; its Core is closed");
    }
    if (core == null) {
      coreFailed = true;
      core = opener.apply(dataDirectory());
      coreFailed = false;
      if (interrupted) {
        // Ctrl+C arrived while Spring was starting, which cannot be cut short.
        close();
        throw cancelled();
      }
    }
    return core;
  }

  /**
   * What the project, task and plan commands work through: the documents of the API, whoever
   * produces them (D-30, ADR 0013). Chosen on first use: the running {@code docgen serve} of the
   * data directory when there is one, else the Core of this process.
   *
   * <p>Against a server, Ctrl+C stops waiting for the answer at once. The server finishes what it
   * was doing on its own: each change is one transaction, so it is either made or not.
   */
  public synchronized Gateway gateway() {
    if (interrupted) {
      throw cancelled();
    }
    if (closed) {
      throw new IllegalStateException("This invocation is over; its gateway is closed");
    }
    if (gateway == null) {
      // A Core already open here holds the lock, so no server can be running.
      Optional<RemoteGateway> server =
          core == null ? serverConnector.apply(dataDirectory()) : Optional.empty();
      if (server.isPresent()) {
        RemoteGateway remote = server.get();
        onInterrupt(remote::abort);
        gateway = remote;
      } else {
        gateway = new LocalGateway(core());
      }
    }
    return gateway;
  }

  /**
   * What the user reads about a failure, for a command that reports it and goes on. A command that
   * cannot go on lets the failure through, and it is reported in the same words.
   */
  public CliException explain(RuntimeException failure) {
    ErrorReporter.Failure shown = new ErrorReporter(this).classify(failure);
    return new CliException(shown.exitCode(), shown.code(), shown.message(), shown.hint());
  }

  /** Whether this invocation tried to open the Core and it did not start. */
  synchronized boolean coreFailed() {
    return coreFailed;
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
   * Whether {@link #ask} can reach a person: a terminal, without {@code --non-interactive}, and
   * with text output, because the question follows what it is about on standard output.
   */
  public boolean canAsk() {
    return prompter != null && !options.nonInteractive() && !options.json();
  }

  /**
   * Asks a question that {@code --yes} never answers: the approval of a plan is given while reading
   * it, not in advance (D-35). Check {@link #canAsk} first.
   *
   * @throws IllegalStateException when nobody can answer
   */
  public boolean ask(String question) {
    return answer(question, () -> prompter.confirm(question));
  }

  /** Asks for one line of text; empty when the person gives none. Check {@link #canAsk} first. */
  public String askText(String question) {
    return answer(question, () -> prompter.read(question));
  }

  /**
   * Waits for the person. After Ctrl+C the console may return as if the line were empty, and that
   * is not an answer: the command ends instead.
   */
  private <T> T answer(String question, Supplier<T> asked) {
    if (!canAsk()) {
      throw new IllegalStateException("No one to ask: " + question);
    }
    asking = true;
    try {
      T answer = asked.get();
      checkInterrupted();
      return answer;
    } finally {
      asking = false;
    }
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

  /**
   * Registers how to stop the step that is about to run, such as an AI operation, when the user
   * presses Ctrl+C. Close the result as soon as the step is over. The action runs at most once, on
   * the shutdown hook's thread, and at once when Ctrl+C was pressed before this call.
   */
  public Registration onInterrupt(Runnable action) {
    Objects.requireNonNull(action, "action");
    AtomicBoolean ran = new AtomicBoolean();
    Runnable once =
        () -> {
          if (ran.compareAndSet(false, true)) {
            action.run();
          }
        };
    interruptActions.add(once);
    // interrupt() sets the flag before it reads the list, and this method adds to the list before
    // it reads the flag, so at least one of the two runs the action; `once` keeps it to one run.
    if (interrupted) {
      runQuietly(once);
    }
    return () -> interruptActions.remove(once);
  }

  /** An action registered with {@link #onInterrupt}; closing it unregisters the action. */
  @FunctionalInterface
  public interface Registration extends AutoCloseable {
    @Override
    void close();
  }

  /**
   * What Ctrl+C prints before it stops the command; {@code Cancelling...} unless the command says
   * otherwise. For {@code docgen serve} Ctrl+C is the normal way to stop, not a cancellation.
   */
  public void interruptNotice(String notice) {
    this.interruptNotice = Objects.requireNonNull(notice, "notice");
  }

  /**
   * What the command reports as its end after Ctrl+C, when "cancelled" is not the whole story: a
   * task that can be resumed, or one that goes on in the server.
   */
  public void interruptReport(String message, String hint) {
    this.interruptReport = new InterruptReport(Objects.requireNonNull(message, "message"), hint);
  }

  /** Whether the user pressed Ctrl+C during this invocation. */
  public boolean interrupted() {
    return interrupted;
  }

  /**
   * Ends the command when the user pressed Ctrl+C, for steps that cannot be stopped from outside
   * and are checked once they return.
   */
  public void checkInterrupted() {
    if (interrupted) {
      throw cancelled();
    }
  }

  /**
   * Stops the command on Ctrl+C or a stop signal (SIGTERM, sent by {@code kill} and by service
   * managers). Called on the shutdown hook's thread; once this returns the JVM exits with 130 after
   * Ctrl+C and 143 after SIGTERM, whatever the command does next.
   *
   * <p>A hook also runs on a normal exit, after {@link #finish()}: then there is nothing to do.
   *
   * @param grace how long the command gets to stop and close the Core on its own
   */
  public void interrupt(Duration grace) {
    if (finished.getCount() == 0) {
      return;
    }
    interrupted = true;
    log.info("Interrupted (Ctrl+C or a stop signal): cancelling the command");
    output().notice(interruptNotice);
    interruptActions.forEach(CliContext::runQuietly);
    // A command that waits for an answer cannot stop on its own: nothing interrupts a read from the
    // console, and there is no step to finish, so there is nothing to give time to.
    boolean stuckInQuestion = asking;
    if (!stuckInQuestion) {
      if (await(grace)) {
        return;
      }
      log.warn("The command did not stop within {} s; closing DocGen", grace.toSeconds());
    }
    close();
    if (stuckInQuestion || !await(REPORT_WAIT)) {
      reportCancelled();
    }
  }

  /**
   * Reports the cancellation on standard error, once: the command and the shutdown hook may both
   * try.
   */
  public void reportCancelled() {
    if (cancellationReported.compareAndSet(false, true)) {
      InterruptReport report = interruptReport;
      output().error("CANCELLED", report.message(), report.hint(), ExitCodes.INTERRUPTED);
    }
  }

  /** Marks the invocation as over, Core closed: the shutdown hook then has nothing to wait for. */
  void finish() {
    finished.countDown();
  }

  private boolean await(Duration timeout) {
    try {
      return finished.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private static void runQuietly(Runnable action) {
    try {
      action.run();
    } catch (RuntimeException e) {
      log.warn("Cancelling the running step failed", e);
    }
  }

  private static CliException cancelled() {
    return new CliException(
        ExitCodes.INTERRUPTED, "CANCELLED", "The operation was cancelled.", null);
  }

  /** Stops the Core if this invocation opened it. Safe to call twice. */
  @Override
  public synchronized void close() {
    closed = true;
    if (gateway != null) {
      try {
        gateway.close();
      } finally {
        gateway = null;
      }
    }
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
