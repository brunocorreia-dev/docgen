package io.github.brunocorreiadev.docgen.backend.bootstrap;

import io.github.brunocorreiadev.docgen.backend.logging.LogFiles;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.SingleInstanceLock;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Owns everything a running DocGen instance holds: the data directory, the single-instance lock and
 * the Spring context. Closing it releases them in reverse order.
 *
 * <p>Kept free of JavaFX so the full start/stop sequence is testable without a display.
 */
public final class ApplicationLifecycle implements AutoCloseable {

  private final SingleInstanceLock lock;
  private final RunningApplication application;
  private boolean closed;

  private ApplicationLifecycle(SingleInstanceLock lock, RunningApplication application) {
    this.lock = lock;
    this.application = application;
  }

  /**
   * Starts the desktop application's instance; see {@link #start(Class, Path, RuntimeMode,
   * String...)}.
   */
  public static Optional<ApplicationLifecycle> start(
      Class<?> primarySource, Path dataDirectoryPath, String... args) throws IOException {
    return start(primarySource, dataDirectoryPath, RuntimeMode.DESKTOP, args);
  }

  /**
   * Prepares the data directory, takes the instance lock and starts the Spring context.
   *
   * <p>The lock comes first: two processes must never open the same database (ADR 0013), whatever
   * interface each one serves.
   *
   * @return the started instance, or empty if another DocGen instance already uses this data
   *     directory
   */
  public static Optional<ApplicationLifecycle> start(
      Class<?> primarySource, Path dataDirectoryPath, RuntimeMode mode, String... args)
      throws IOException {
    Objects.requireNonNull(primarySource, "primarySource");
    Objects.requireNonNull(mode, "mode");
    DataDirectory dataDirectory = DataDirectory.ensureCreated(dataDirectoryPath);
    Optional<SingleInstanceLock> lock = SingleInstanceLock.tryAcquire(dataDirectory.lockFile());
    if (lock.isEmpty()) {
      return Optional.empty();
    }
    try {
      RunningApplication application =
          DocGenBootstrap.start(primarySource, dataDirectory, mode, args);
      return Optional.of(new ApplicationLifecycle(lock.get(), application));
    } catch (RuntimeException startupFailure) {
      // Spring configures logging before it creates beans, so the log file may already be open.
      LogFiles.release(dataDirectory.logFile());
      try {
        lock.get().close();
      } catch (IOException releaseFailure) {
        startupFailure.addSuppressed(releaseFailure);
      }
      throw startupFailure;
    }
  }

  public RunningApplication application() {
    return application;
  }

  public DataDirectory dataDirectory() {
    return application.dataDirectory();
  }

  /** Stops the Spring context, then releases the instance lock. Safe to call twice. */
  @Override
  public synchronized void close() {
    if (closed) {
      return;
    }
    closed = true;
    try {
      application.close();
    } finally {
      try {
        lock.close();
      } catch (IOException e) {
        throw new UncheckedIOException("Could not release the instance lock", e);
      }
    }
  }
}
