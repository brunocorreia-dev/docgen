package io.github.brunocorreiadev.docgen.backend.platform;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Objects;
import java.util.Set;

/** The application data directory and the well-known locations inside it. */
public final class DataDirectory {

  private static final String DATABASE = "database";

  private static final Set<PosixFilePermission> OWNER_ONLY =
      PosixFilePermissions.fromString("rwx------");

  private final Path root;

  private DataDirectory(Path root) {
    this.root = root;
  }

  /**
   * Creates the directory if needed and returns it.
   *
   * <p>On POSIX systems the directory must belong to the current user and is made readable only by
   * its owner (threat T-21): a new directory is created that way, and an existing one that grants
   * access to group or others is restricted, since the database, logs and documents live in it. A
   * directory owned by another user, a path that is not a directory and a symbolic link are
   * rejected.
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
    }
    restrictToOwner(normalized);
    return new DataDirectory(normalized);
  }

  /** Whether DocGen already keeps its data in this folder. It only looks and creates nothing. */
  public static boolean isSetUp(Path root) {
    return Files.isDirectory(root.resolve(DATABASE));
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

  /** H2 database files (ADR 0003). */
  public Path databaseDirectory() {
    return root.resolve(DATABASE);
  }

  /** The database key, sealed for the current user (ADR 0008). */
  public Path keysDirectory() {
    return root.resolve("keys");
  }

  /** Database copies taken before a pending migration runs (ADR 0003). */
  public Path backupsDirectory() {
    return root.resolve("backups");
  }

  /**
   * Files that are valid only while a process runs, such as the server's discovery file (ADR 0013).
   * Whoever writes here keeps the directory private to the user, as the keys directory.
   */
  public Path runtimeDirectory() {
    return root.resolve("runtime");
  }

  private static void restrictToOwner(Path directory) throws IOException {
    if (!Files.getFileStore(directory).supportsFileAttributeView("posix")) {
      return; // Windows: %LOCALAPPDATA% is already private to the user through its ACL.
    }
    UserPrincipal currentUser =
        directory
            .getFileSystem()
            .getUserPrincipalLookupService()
            .lookupPrincipalByName(System.getProperty("user.name"));
    UserPrincipal owner = Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS);
    if (!owner.equals(currentUser)) {
      throw new IOException(
          "Data directory " + directory + " belongs to " + owner.getName() + ", not to the user");
    }
    Set<PosixFilePermission> current =
        Files.getPosixFilePermissions(directory, LinkOption.NOFOLLOW_LINKS);
    if (!current.equals(OWNER_ONLY)) {
      Files.setPosixFilePermissions(directory, OWNER_ONLY);
    }
  }

  @Override
  public String toString() {
    return root.toString();
  }
}
