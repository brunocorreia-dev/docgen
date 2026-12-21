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
      throw StartFailures.dataDirectoryUnusable(dataDirectory, e);
    }
    // Only one process may open the database (ADR 0013): the desktop application, another
    // command or the local server.
    return started.map(InProcessCore::new).orElseThrow(() -> StartFailures.busy(dataDirectory));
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
