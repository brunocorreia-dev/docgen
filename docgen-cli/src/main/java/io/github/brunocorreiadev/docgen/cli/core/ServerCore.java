package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.api.ApiApplication;
import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.backend.bootstrap.ApplicationLifecycle;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import java.io.IOException;
import java.net.BindException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * The Core started as the local server ({@code docgen serve}, ADR 0013, item 2): this process takes
 * the instance lock, starts Spring in {@link RuntimeMode#SERVER} with the REST API, and publishes
 * the discovery file through which other {@code docgen} commands find it.
 */
public final class ServerCore implements CoreAccess {

  private final ApplicationLifecycle lifecycle;

  private ServerCore(ApplicationLifecycle lifecycle) {
    this.lifecycle = lifecycle;
  }

  /**
   * Starts the server on the given data directory.
   *
   * @param port TCP port on the loopback address; 0 lets the system choose a free one
   * @throws CliException with {@link ExitCodes#CONFLICT} when another DocGen process holds the data
   *     directory, or when another program uses the port
   */
  public static ServerCore start(Path dataDirectory, int port) {
    Objects.requireNonNull(dataDirectory, "dataDirectory");
    Optional<ApplicationLifecycle> started;
    try {
      started =
          ApplicationLifecycle.start(
              ApiApplication.class, dataDirectory, RuntimeMode.SERVER, "--server.port=" + port);
    } catch (IOException e) {
      throw StartFailures.dataDirectoryUnusable(dataDirectory, e);
    } catch (RuntimeException e) {
      if (portInUse(e)) {
        throw new CliException(
            ExitCodes.CONFLICT,
            "PORT_IN_USE",
            "Port " + port + " on 127.0.0.1 is in use by another program.",
            "Choose another port with --port, or --port 0 for any free port.");
      }
      throw e;
    }
    return started.map(ServerCore::new).orElseThrow(() -> StartFailures.busy(dataDirectory));
  }

  /** Tomcat reports a taken port as a BindException somewhere in the cause chain. */
  private static boolean portInUse(Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof BindException) {
        return true;
      }
    }
    return false;
  }

  /**
   * What clients read to find this server. Empty only when the server listens on a specific
   * non-loopback address, which the CLI does not call (ADR 0012).
   */
  public Optional<ServerDiscovery> discovery() {
    try {
      return ServerDiscovery.read(ServerDiscovery.file(dataDirectory()));
    } catch (IOException e) {
      return Optional.empty();
    }
  }

  /** The port the server listens on, also when it was chosen by the system ({@code --port 0}). */
  public int port() {
    // Spring Boot publishes the bound port here once the web server listens.
    return lifecycle
        .application()
        .context()
        .getEnvironment()
        .getRequiredProperty("local.server.port", Integer.class);
  }

  /** Whether the server still runs; false after a fatal error closed its context. */
  public boolean isRunning() {
    return lifecycle.application().isRunning();
  }

  @Override
  public <T> T service(Class<T> type) {
    return lifecycle.application().context().getBean(type);
  }

  @Override
  public DataDirectory dataDirectory() {
    return lifecycle.dataDirectory();
  }

  /** Stops the server: the discovery file goes first, then the API, then the lock. Idempotent. */
  @Override
  public void close() {
    lifecycle.close();
  }
}
