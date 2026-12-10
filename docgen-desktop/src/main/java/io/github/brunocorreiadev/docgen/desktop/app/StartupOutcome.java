package io.github.brunocorreiadev.docgen.desktop.app;

import io.github.brunocorreiadev.docgen.backend.bootstrap.ApplicationLifecycle;
import java.nio.file.Path;
import java.util.Objects;

/** Result of the non-UI startup work done in {@code Application.init()}. */
sealed interface StartupOutcome {

  /** The backend is running and this process owns the data directory. */
  record Started(ApplicationLifecycle lifecycle) implements StartupOutcome {
    public Started {
      Objects.requireNonNull(lifecycle, "lifecycle");
    }
  }

  /** Another DocGen process already holds the lock on this data directory. */
  record AlreadyRunning(Path dataDirectory) implements StartupOutcome {}

  /** Startup failed; the details are in the log. */
  record Failed(Throwable cause) implements StartupOutcome {}

  /** Runs the startup sequence; never throws. */
  static StartupOutcome run(Class<?> primarySource, Path dataDirectory, String... args) {
    try {
      return ApplicationLifecycle.start(primarySource, dataDirectory, args)
          .<StartupOutcome>map(Started::new)
          .orElseGet(() -> new AlreadyRunning(dataDirectory));
    } catch (Exception | LinkageError e) {
      return new Failed(e);
    }
  }
}
