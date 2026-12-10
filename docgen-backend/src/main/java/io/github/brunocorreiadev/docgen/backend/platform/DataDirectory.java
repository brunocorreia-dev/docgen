package io.github.brunocorreiadev.docgen.backend.platform;

import io.github.brunocorreiadev.docgen.backend.tasks.ThreadGuard;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;
import java.util.Set;

/** The application data directory and the well-known locations inside it. */
public final class DataDirectory {

  private static final Set<PosixFilePermission> OWNER_ONLY =
      PosixFilePermissions.fromString("rwx------");

  private final Path root;

  private DataDirectory(Path root) {
    this.root = root;
  }

  /**
   * Creates the directory if needed and returns it.
   *
   * <p>A directory created here is readable only by its owner on POSIX systems (threat T-21). An
   * existing directory keeps its permissions. A path that exists but is not a directory, or is a
   * symbolic link, is rejected.
   */
  public static DataDirectory ensureCreated(Path root) throws IOException {
    ThreadGuard.requireNotUiThread("create data directory");
    Path normalized = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
    if (Files.isSymbolicLink(normalized)) {
      throw new IOException("Data directory must not be a symbolic link: " + normalized);
    }
    if (Files.exists(normalized, LinkOption.NOFOLLOW_LINKS)) {
      if (!Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
        throw new FileAlreadyExistsException(normalized.toString(), null, "not a directory");
      }
    } else {
      Files.createDirectories(normalized);
      restrictToOwner(normalized);
    }
    return new DataDirectory(normalized);
  }

  public Path root() {
    return root;
  }

  public Path logsDirectory() {
    return root.resolve("logs");
  }

  public Path logFile() {
    return logsDirectory().resolve("docgen.log");
  }

  public Path lockFile() {
    return root.resolve("docgen.lock");
  }

  private static void restrictToOwner(Path directory) throws IOException {
    if (Files.getFileStore(directory).supportsFileAttributeView("posix")) {
      Files.setPosixFilePermissions(directory, OWNER_ONLY);
    }
  }

  @Override
  public String toString() {
    return root.toString();
  }
}
