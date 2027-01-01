package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * A request to stop the server of a data directory, left in its runtime directory (ADR 0013).
 *
 * <p>No process is signalled or ended from outside: the server itself reads the request and stops
 * as it does after Ctrl+C. The runtime directory is private to the user, so nobody else can ask.
 * The request names one run, so it never reaches another server, nor a program that got the same
 * PID later. It works the same on Windows, where a program cannot send Ctrl+C to the terminal of
 * another one.
 */
public final class StopRequest {

  static final String FILE_NAME = "stop";

  /** Far above a real request: a PID and a time. */
  private static final int MAX_BYTES = 128;

  private StopRequest() {}

  /** Asks this run of the server to stop. A request left for an earlier run is replaced. */
  public static void leave(DataDirectory data, ServerDiscovery server) throws IOException {
    Files.writeString(
        file(data),
        run(server),
        StandardOpenOption.CREATE,
        StandardOpenOption.TRUNCATE_EXISTING,
        StandardOpenOption.WRITE,
        LinkOption.NOFOLLOW_LINKS);
  }

  /** Whether somebody asked this run of the server to stop. */
  public static boolean isLeft(DataDirectory data, ServerDiscovery server) {
    try (InputStream in = Files.newInputStream(file(data), LinkOption.NOFOLLOW_LINKS)) {
      byte[] content = in.readNBytes(MAX_BYTES);
      return run(server).equals(new String(content, StandardCharsets.UTF_8));
    } catch (NoSuchFileException e) {
      return false;
    } catch (IOException e) {
      // Read again in a moment; Ctrl+C always works.
      return false;
    }
  }

  /** Removes the request, whoever it was for. Only the holder of the data directory calls it. */
  public static void clear(DataDirectory data) throws IOException {
    Files.deleteIfExists(file(data));
  }

  private static Path file(DataDirectory data) {
    return data.runtimeDirectory().resolve(FILE_NAME);
  }

  private static String run(ServerDiscovery server) {
    return server.pid() + " " + server.startedAt();
  }
}
