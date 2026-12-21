package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.backend.bootstrap.ApplicationLifecycle;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Core started inside the CLI process (ADR 0013, case 1): this process takes the instance lock,
 * starts Spring in {@link RuntimeMode#CLI} and stops it when the command ends.
 */
public final class InProcessCore implements CoreAccess {

  private static final Logger log = LoggerFactory.getLogger(InProcessCore.class);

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
    InProcessCore core =
        started.map(InProcessCore::new).orElseThrow(() -> StartFailures.busy(dataDirectory));
    removeStaleDiscovery(core.dataDirectory());
    return core;
  }

  /**
   * This process holds the lock now, so no server of this data directory runs: a discovery file is
   * what a server that died left behind (ADR 0013, case 3). Leaving it would cost every later
   * command a look at a dead PID, or worse, a PID reused by another program.
   */
  private static void removeStaleDiscovery(DataDirectory dataDirectory) {
    try {
      if (ServerDiscovery.deleteStale(dataDirectory)) {
        log.info("Removed the discovery file of a server that did not stop cleanly");
      }
    } catch (IOException e) {
      // Harmless: the next server replaces the file, and clients check the PID before using it.
      log.warn("Could not remove a stale discovery file: {}", e.toString());
    }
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
