package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.api.model.VersionInfo;
import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.VersionProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides, for each command, whether the work goes to a running {@code docgen serve} or to a Core
 * started in this process (D-30, ADR 0013).
 *
 * <p>The discovery file is a hint, never proof: a server killed without warning leaves it behind,
 * and its PID may later belong to another program. So the file is believed only when its process is
 * alive <em>and</em> the address answers {@code GET /system/version} with the token. Anything less
 * means no server: the command opens the Core here, which either takes the lock (and removes the
 * stale file) or is refused by whoever holds it, with a message that names the holder.
 */
public final class ServerLocator {

  private static final Logger log = LoggerFactory.getLogger(ServerLocator.class);

  private ServerLocator() {}

  /**
   * A gateway to the server of {@code dataRoot}, already checked to answer with this CLI's
   * contract; empty when the command should run the Core in this process.
   *
   * @throws CliException {@code SERVER_RUNNING} when the server answers with another version of the
   *     contract: its answers could not be read reliably, and the Core cannot be opened beside it
   */
  public static Optional<RemoteGateway> connect(Path dataRoot) {
    Optional<ServerDiscovery> found = read(dataRoot);
    if (found.isEmpty()) {
      return Optional.empty();
    }
    ServerDiscovery server = found.get();
    if (!StartFailures.alive(server)) {
      log.info("Ignoring the discovery file of a server that is gone: {}", server);
      return Optional.empty();
    }
    RemoteGateway gateway = new RemoteGateway(server, VersionProvider.applicationVersion());
    VersionInfo version;
    try {
      version = gateway.version();
    } catch (CliException e) {
      gateway.close();
      if (e.exitCode() == ExitCodes.INTERRUPTED) {
        throw e;
      }
      log.info("The server of the discovery file does not answer ({}): {}", e.code(), server);
      return Optional.empty();
    }
    if (!ApiVersion.CONTRACT.equals(version.apiContract())) {
      gateway.close();
      throw new CliException(
          ExitCodes.CONFLICT,
          "SERVER_RUNNING",
          "A DocGen server of another version is running at "
              + server.baseUrl()
              + " (PID "
              + server.pid()
              + "): it speaks API "
              + version.apiContract()
              + ", this docgen speaks "
              + ApiVersion.CONTRACT
              + ".",
          "Use the docgen of the server's installation, or stop the server with Ctrl+C in its"
              + " terminal.");
    }
    log.debug("Sending the command to {}", server);
    return Optional.of(gateway);
  }

  /**
   * The server of the discovery file, when its process is alive. That does not prove that the
   * process is a server of DocGen: {@link #connect} does.
   */
  public static Optional<ServerDiscovery> alive(Path dataRoot) {
    return read(dataRoot).filter(StartFailures::alive);
  }

  /**
   * The discovery file of {@code dataRoot}. A data directory that does not exist yet has none, and
   * looking must not create it. One that belongs to another user is refused by {@link
   * DataDirectory#ensureCreated}: its file could send the commands, and the paths they carry, to a
   * server of that user.
   */
  private static Optional<ServerDiscovery> read(Path dataRoot) {
    if (!Files.isDirectory(dataRoot, LinkOption.NOFOLLOW_LINKS)) {
      return Optional.empty();
    }
    try {
      return ServerDiscovery.read(ServerDiscovery.file(DataDirectory.ensureCreated(dataRoot)));
    } catch (IOException e) {
      // Opening the Core reports the same problem with a message the user can act on.
      log.debug("No discovery file read in {}: {}", dataRoot, e.toString());
      return Optional.empty();
    }
  }
}
