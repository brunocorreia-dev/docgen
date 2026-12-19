package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.backend.bootstrap.ApplicationLifecycle;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * The Core started inside the CLI process (ADR 0013, case 1): this process takes the instance lock,
 * starts Spring in {@link RuntimeMode#CLI} and stops it when the command ends.
 */
public final class InProcessCore implements CoreAccess {

  private final ApplicationLifecycle lifecycle;

  private InProcessCore(ApplicationLifecycle lifecycle) {
    this.lifecycle = lifecycle;
  }

  /**
   * Starts the Core on the given data directory.
   *
   * @throws CliException with {@link ExitCodes#CONFLICT} when another DocGen process holds the data
   *     directory: the desktop application or another command
   */
  public static InProcessCore open(Path dataDirectory) {
    Objects.requireNonNull(dataDirectory, "dataDirectory");
    Optional<ApplicationLifecycle> started;
    try {
      started = ApplicationLifecycle.start(CliApplication.class, dataDirectory, RuntimeMode.CLI);
    } catch (IOException e) {
      // A data directory that cannot be created or written (permissions, read-only disk) is an
      // environment problem the user can fix, not a bug: say where and why.
      throw new CliException(
          ExitCodes.UNAVAILABLE,
          "DEPENDENCY_UNAVAILABLE",
          "The data directory cannot be used: " + dataDirectory + " (" + e.getMessage() + ")",
          "Check its permissions, or choose another one with --data-dir.");
    }
    // Only one process may open the database (ADR 0013). Until the local server exists (B4), the
    // only holders are the desktop application and another CLI command.
    return started
        .map(InProcessCore::new)
        .orElseThrow(() ->
            new CliException(
                ExitCodes.CONFLICT,
                "INSTANCE_BUSY",
                "Another DocGen process is using the data directory " + dataDirectory + ".",
                "Close the DocGen desktop app, or wait for the other docgen command to finish."));
  }

  @Override
  public <T> T service(Class<T> type) {
    return lifecycle.application().context().getBean(type);
  }

  @Override
  public DataDirectory dataDirectory() {
    return lifecycle.dataDirectory();
  }

  @Override
  public void close() {
    lifecycle.close();
  }
}
