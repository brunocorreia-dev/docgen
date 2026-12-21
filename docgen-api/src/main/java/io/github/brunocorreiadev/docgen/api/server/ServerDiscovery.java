package io.github.brunocorreiadev.docgen.api.server;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The discovery file a running server publishes at {@code <data>/runtime/server.json} (ADR 0013,
 * item 2), and the only way a CLI learns where the server listens and which token it accepts.
 *
 * <p>The file holds the bearer token, so it is private to the user: the directory is {@code
 * rwx------} and the file {@code rw-------} on POSIX; on Windows the data directory's ACL already
 * keeps other users out. A reader treats the content as untrusted all the same: {@link #read}
 * rejects a file that is too large, a symbolic link, or one whose fields do not have the expected
 * shape, so a damaged file never puts arbitrary text into an HTTP header.
 *
 * @param format version of this file's layout; a reader ignores a file with another value
 * @param pid process that runs the server, for the CLI's liveness check
 * @param host loopback literal the server listens on
 * @param port TCP port the server listens on
 * @param token bearer token of this run; {@link #toString()} never shows it
 * @param version the application's version
 * @param contract version of the API contract the server implements
 * @param startedAt when the server became ready (ISO 8601, UTC)
 */
public record ServerDiscovery(
    int format,
    long pid,
    String host,
    int port,
    String token,
    String version,
    String contract,
    String startedAt) {

  /** Layout written by this build. A change that old readers cannot follow increments it. */
  public static final int FORMAT = 1;

  static final String FILE_NAME = "server.json";

  /** Far above a real file (~250 bytes); a larger one is not ours. */
  static final int MAX_BYTES = 4096;

  // The token is base64url (ApiCredentials); anything else could split an HTTP header.
  private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{32,128}");
  private static final Pattern IPV4_LOOPBACK =
      Pattern.compile("127\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)){2}");
  private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z.+_-]{1,64}");
  private static final Set<PosixFilePermission> OWNER_DIRECTORY =
      PosixFilePermissions.fromString("rwx------");
  private static final Set<PosixFilePermission> OWNER_FILE =
      PosixFilePermissions.fromString("rw-------");
  private static final JsonMapper JSON =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  /** Where the server of {@code dataDirectory} publishes the file. */
  public static Path file(DataDirectory dataDirectory) {
    return dataDirectory.runtimeDirectory().resolve(FILE_NAME);
  }

  /** The base URL clients call, such as {@code http://127.0.0.1:7311}. */
  public String baseUrl() {
    String literal = host.indexOf(':') >= 0 ? "[" + host + "]" : host;
    return "http://" + literal + ":" + port;
  }

  /**
   * Reads the file. Empty when there is none, and also when its content is not a valid discovery
   * file: either way no server can be reached through it, and the caller treats it as stale.
   */
  public static Optional<ServerDiscovery> read(Path file) throws IOException {
    if (Files.isSymbolicLink(file)) {
      return Optional.empty();
    }
    byte[] content;
    try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
      content = in.readNBytes(MAX_BYTES + 1);
    } catch (NoSuchFileException e) {
      return Optional.empty();
    }
    if (content.length > MAX_BYTES) {
      return Optional.empty();
    }
    try {
      ServerDiscovery discovery = JSON.readValue(content, ServerDiscovery.class);
      return discovery != null && discovery.wellFormed()
          ? Optional.of(discovery)
          : Optional.empty();
    } catch (JacksonException e) {
      return Optional.empty();
    }
  }

  /** Whether every field has the shape this build writes. */
  boolean wellFormed() {
    return format == FORMAT
        && pid > 0
        && port > 0
        && port <= 65535
        && host != null
        && (IPV4_LOOPBACK.matcher(host).matches() || host.equals("::1"))
        && token != null
        && TOKEN.matcher(token).matches()
        && version != null
        && VERSION.matcher(version).matches()
        && contract != null
        && VERSION.matcher(contract).matches()
        && isInstant(startedAt);
  }

  /**
   * Writes the file whole: readers see the previous file or this one, never a part. Only the
   * process that holds the data directory's lock calls this, so a file already there is stale and
   * is replaced.
   */
  void write(Path file) throws IOException {
    Path directory = file.getParent();
    if (Files.isSymbolicLink(directory)) {
      throw new IOException("The runtime directory must not be a symbolic link: " + directory);
    }
    Files.createDirectories(directory);
    boolean posix = Files.getFileStore(directory).supportsFileAttributeView("posix");
    if (posix) {
      Files.setPosixFilePermissions(directory, OWNER_DIRECTORY);
    }
    Path partial = file.resolveSibling(FILE_NAME + ".partial");
    Files.deleteIfExists(partial);
    if (posix) {
      // Created private: the token is never readable by others, not even for an instant.
      Files.createFile(partial, PosixFilePermissions.asFileAttribute(OWNER_FILE));
    } else {
      Files.createFile(partial);
    }
    try {
      Files.write(partial, JSON.writeValueAsBytes(this));
      try {
        Files.move(
            partial, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(partial);
    }
  }

  /**
   * Deletes {@code file} if it still describes the run whose token is {@code token}. Returns
   * whether it did. Called while the lock is still held, so no other server can have replaced the
   * file between the check and the delete.
   */
  static boolean deleteIfOwnedBy(Path file, String token) throws IOException {
    Optional<ServerDiscovery> current = read(file);
    if (current.isEmpty() || !current.get().token().equals(token)) {
      return false;
    }
    return Files.deleteIfExists(file);
  }

  /**
   * Deletes the discovery file a server left behind when it did not stop cleanly (killed, power
   * cut). Returns whether there was one.
   *
   * <p>Call it only while holding the data directory's instance lock: no server of this data
   * directory can run then, so any file found is stale. Without the cleanup, every command would
   * read the file, find its process gone and ignore it, but a later process could reuse the PID.
   */
  public static boolean deleteStale(DataDirectory dataDirectory) throws IOException {
    return Files.deleteIfExists(file(dataDirectory));
  }

  /** Without the token, so the record can be logged. */
  @Override
  public String toString() {
    return "ServerDiscovery[pid="
        + pid
        + ", url="
        + baseUrl()
        + ", version="
        + version
        + ", contract="
        + contract
        + ", startedAt="
        + startedAt
        + "]";
  }

  private static boolean isInstant(String text) {
    if (text == null || text.length() > 40) {
      return false;
    }
    try {
      Instant.parse(text);
      return true;
    } catch (DateTimeParseException e) {
      return false;
    }
  }
}
