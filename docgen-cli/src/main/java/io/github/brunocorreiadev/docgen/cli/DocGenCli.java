package io.github.brunocorreiadev.docgen.cli;

import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.slf4j.LoggerFactory;

/** Entry point of the {@code docgen} command (ADR 0011). */
public final class DocGenCli {

  static final String LOGBACK_CONFIGURATION_PROPERTY = "logback.configurationFile";
  static final String QUIET_LOGBACK_CONFIGURATION = "docgen-cli-logback.xml";

  private DocGenCli() {}

  /**
   * How long a command gets, after Ctrl+C, to stop its running step and close the Core before the
   * hook closes the Core itself. Cancelling an AI operation takes well under a second; closing the
   * Core waits for the AI lanes and the engine's own shutdown grace.
   */
  static final Duration INTERRUPT_GRACE = Duration.ofSeconds(15);

  public static void main(String[] args) {
    silenceLoggingUntilTheCoreStarts();
    PrintWriter out = writer(System.out);
    PrintWriter err = writer(System.err);
    // JSON goes out in ASCII unless everything here is UTF-8: a script reads it, and not a console.
    boolean unicode = isUtf8(System.out) && isUtf8(System.err);
    CliContext context = CliContext.system(out, err, !unicode);
    // Ctrl+C (SIGINT, or CTRL_C_EVENT on Windows) runs the shutdown hooks and then exits with 130;
    // SIGTERM does the same and exits with 143. A process started in the background by a script
    // ignores SIGINT (POSIX), and the JVM keeps it ignored: there, only SIGTERM stops it cleanly.
    // Spring's own hook is off in CLI mode, so this one decides the order: cancel, report, close.
    Runtime.getRuntime()
        .addShutdownHook(new Thread(() -> context.interrupt(INTERRUPT_GRACE), "docgen-interrupt"));
    int exitCode = Cli.run(context, TypedArguments.of(args));
    System.exit(exitCode);
  }

  /**
   * Starts Logback with a configuration that logs nothing, then forgets the property.
   *
   * <p>Without a configuration Logback prints DEBUG lines on standard output, which would break
   * {@code --output json} and scripts. Once a command opens the Core, Spring Boot replaces this
   * configuration with the backend's logback-spring.xml (log file in the data directory). The
   * property is cleared right after Logback reads it, because Spring Boot warns about it otherwise.
   * A value set by the user is left alone.
   */
  private static void silenceLoggingUntilTheCoreStarts() {
    if (System.getProperty(LOGBACK_CONFIGURATION_PROPERTY) != null) {
      return;
    }
    System.setProperty(LOGBACK_CONFIGURATION_PROPERTY, QUIET_LOGBACK_CONFIGURATION);
    try {
      LoggerFactory.getILoggerFactory();
    } finally {
      System.clearProperty(LOGBACK_CONFIGURATION_PROPERTY);
    }
  }

  private static boolean isUtf8(PrintStream stream) {
    return StandardCharsets.UTF_8.equals(stream.charset())
        && StandardCharsets.UTF_8.equals(OutputCharset.of(stream));
  }

  /** Writes in the console's own charset (Windows consoles are not always UTF-8). */
  private static PrintWriter writer(PrintStream stream) {
    return new PrintWriter(new OutputStreamWriter(stream, OutputCharset.of(stream)), true);
  }
}
