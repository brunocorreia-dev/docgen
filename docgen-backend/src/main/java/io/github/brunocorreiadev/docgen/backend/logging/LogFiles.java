package io.github.brunocorreiadev.docgen.backend.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.FileAppender;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import org.slf4j.LoggerFactory;

/**
 * Releases the log file of a data directory.
 *
 * <p>Logback is configured once per JVM and outlives the Spring context, so its file appender keeps
 * {@code docgen.log} open after the context closes. On Windows an open file cannot be deleted or
 * moved, which would keep the data directory busy.
 */
public final class LogFiles {

  private LogFiles() {}

  /** Stops and detaches every Logback file appender that writes to {@code logFile}. */
  public static void release(Path logFile) {
    for (Match match : appendersWriting(logFile)) {
      match.logger().detachAppender(match.appender());
      match.appender().stop();
    }
  }

  /** Whether an active Logback appender still writes to {@code logFile}. */
  public static boolean isOpen(Path logFile) {
    return appendersWriting(logFile).stream().anyMatch(m -> m.appender().isStarted());
  }

  private static List<Match> appendersWriting(Path logFile) {
    Path target = normalize(Objects.requireNonNull(logFile, "logFile"));
    List<Match> matches = new ArrayList<>();
    if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
      return matches;
    }
    for (Logger logger : context.getLoggerList()) {
      Iterator<Appender<ILoggingEvent>> appenders = logger.iteratorForAppenders();
      while (appenders.hasNext()) {
        if (appenders.next() instanceof FileAppender<ILoggingEvent> file
            && file.getFile() != null
            && normalize(Path.of(file.getFile())).equals(target)) {
          matches.add(new Match(logger, file));
        }
      }
    }
    return matches;
  }

  private static Path normalize(Path path) {
    return path.toAbsolutePath().normalize();
  }

  private record Match(Logger logger, FileAppender<ILoggingEvent> appender) {}
}
