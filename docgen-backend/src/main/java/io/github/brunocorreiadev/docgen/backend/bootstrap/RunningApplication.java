package io.github.brunocorreiadev.docgen.backend.bootstrap;

import io.github.brunocorreiadev.docgen.backend.logging.LogFiles;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.time.Duration;
import java.util.Objects;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * A started Spring context. Closing it stops every backend service in order and releases the log
 * file in the data directory.
 */
public final class RunningApplication implements AutoCloseable {

  private final ConfigurableApplicationContext context;
  private final DataDirectory dataDirectory;
  private final Duration startupTime;

  RunningApplication(
      ConfigurableApplicationContext context, DataDirectory dataDirectory, Duration startupTime) {
    this.context = Objects.requireNonNull(context, "context");
    this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
    this.startupTime = Objects.requireNonNull(startupTime, "startupTime");
  }

  public ConfigurableApplicationContext context() {
    return context;
  }

  public DataDirectory dataDirectory() {
    return dataDirectory;
  }

  public Duration startupTime() {
    return startupTime;
  }

  public boolean isRunning() {
    return context.isActive();
  }

  @Override
  public void close() {
    try {
      context.close();
    } finally {
      LogFiles.release(dataDirectory.logFile());
    }
  }
}
