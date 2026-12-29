package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Why the Core could not start in this process, in the words the user sees. */
final class StartFailures {

  private StartFailures() {}

  /**
   * A data directory that cannot be created or written (permissions, read-only disk) is an
   * environment problem the user can fix, not a bug: say where and why.
   */
  static CliException dataDirectoryUnusable(Path dataDirectory, IOException cause) {
    return new CliException(
        ExitCodes.UNAVAILABLE,
        "DEPENDENCY_UNAVAILABLE",
        "The data directory cannot be used: " + dataDirectory + " (" + cause.getMessage() + ")",
        "Check its permissions, or choose another one with --data-dir.");
  }

  /**
   * Another process holds the data directory's lock (ADR 0013). When the discovery file names a
   * live server, the message says where it listens; otherwise the holder is the desktop application
   * or another command.
   */
  static CliException busy(Path dataDirectory) {
    Optional<ServerDiscovery> server = liveServer(dataDirectory);
    if (server.isPresent()) {
      return new CliException(
          ExitCodes.CONFLICT,
          "SERVER_RUNNING",
          "A DocGen server is already running at "
              + server.get().baseUrl()
              + " (PID "
              + server.get().pid()
              + ").",
          "Stop it first, with 'docgen serve --stop' or with Ctrl+C in its terminal.");
    }
    return new CliException(
        ExitCodes.CONFLICT,
        "INSTANCE_BUSY",
        "Another DocGen process is using the data directory " + dataDirectory + ".",
        "Close the DocGen desktop app, or wait for the other docgen command to finish.");
  }

  /**
   * The server the discovery file describes, if its process is alive. The PID alone does not prove
   * the server answers; it is enough to name the lock's likely holder.
   */
  static Optional<ServerDiscovery> liveServer(Path dataDirectory) {
    try {
      // The directory exists: the lock that refused this process lives in it.
      Path file = ServerDiscovery.file(DataDirectory.ensureCreated(dataDirectory));
      return ServerDiscovery.read(file).filter(StartFailures::alive);
    } catch (IOException e) {
      return Optional.empty();
    }
  }

  static boolean alive(ServerDiscovery server) {
    return ProcessHandle.of(server.pid()).map(ProcessHandle::isAlive).orElse(false);
  }
}
