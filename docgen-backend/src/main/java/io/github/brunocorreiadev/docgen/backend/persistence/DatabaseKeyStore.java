package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The key that encrypts the database (ADR 0008): 256 random bits, created on first start and kept
 * in {@code keys/database.key}, sealed by the platform's {@link KeyProtector}.
 *
 * <p>The user never types it, so encryption costs nothing in ease of use. An existing key file is
 * never overwritten, not even by two starts racing: a damaged or foreign one stops the start with
 * {@link DatabaseKeyException}.
 */
public final class DatabaseKeyStore {

  public static final String FILE_NAME = "database.key";
  static final String HEADER = "docgen-database-key-v1";
  static final int KEY_BYTES = 32;

  private static final String PROTECTOR_PREFIX = "protector=";
  private static final Set<PosixFilePermission> OWNER_DIRECTORY =
      PosixFilePermissions.fromString("rwx------");
  private static final Set<PosixFilePermission> OWNER_FILE =
      PosixFilePermissions.fromString("rw-------");

  private final Path keysDirectory;
  private final KeyProtector protector;
  private final SecureRandom random = new SecureRandom();

  DatabaseKeyStore(Path keysDirectory, KeyProtector protector) {
    this.keysDirectory = Objects.requireNonNull(keysDirectory, "keysDirectory");
    this.protector = Objects.requireNonNull(protector, "protector");
  }

  public static DatabaseKeyStore forPlatform(DataDirectory dataDirectory) {
    return new DatabaseKeyStore(
        dataDirectory.keysDirectory(),
        KeyProtector.forCurrentPlatform(OperatingSystem.current() == OperatingSystem.WINDOWS));
  }

  /** Whether a key file is there, readable or not. */
  public boolean exists() {
    return Files.exists(keysDirectory.resolve(FILE_NAME), LinkOption.NOFOLLOW_LINKS);
  }

  /** The key as 64 lowercase hex characters; created and stored if there is none yet. */
  public synchronized String loadOrCreate() {
    Path file = keysDirectory.resolve(FILE_NAME);
    try {
      if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
        return read(file);
      }
      return create(file);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read or create the database key", e);
    }
  }

  private String read(Path file) throws IOException {
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
      throw new DatabaseKeyException("The database key file is not a regular file: " + file);
    }
    List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
    if (lines.size() < 3 || !HEADER.equals(lines.get(0))) {
      throw new DatabaseKeyException("The database key file is damaged: " + file);
    }
    String protectorLine = lines.get(1);
    if (!protectorLine.startsWith(PROTECTOR_PREFIX)) {
      throw new DatabaseKeyException("The database key file is damaged: " + file);
    }
    String protectorId = protectorLine.substring(PROTECTOR_PREFIX.length());
    if (!protectorId.equals(protector.id())) {
      throw new DatabaseKeyException(
          "The database key was sealed with '"
              + protectorId
              + "', which this system does not use ('"
              + protector.id()
              + "'): the data directory comes from another system.");
    }
    byte[] sealed;
    try {
      sealed = Base64.getDecoder().decode(lines.get(2).trim());
    } catch (IllegalArgumentException e) {
      throw new DatabaseKeyException("The database key file is damaged: " + file, e);
    }
    byte[] key = protector.unprotect(sealed);
    try {
      if (key.length != KEY_BYTES) {
        throw new DatabaseKeyException("The database key file is damaged: " + file);
      }
      return HexFormat.of().formatHex(key);
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  /** Stores a new key in {@code file}, unless a key is already there: then that one is read. */
  String create(Path file) throws IOException {
    createPrivateDirectory(keysDirectory);
    byte[] key = new byte[KEY_BYTES];
    random.nextBytes(key);
    try {
      String content =
          HEADER
              + "\n"
              + PROTECTOR_PREFIX
              + protector.id()
              + "\n"
              + Base64.getEncoder().encodeToString(protector.protect(key))
              + "\n";
      Path partial = keysDirectory.resolve(FILE_NAME + ".partial");
      Files.deleteIfExists(partial);
      createPrivateFile(partial);
      Files.writeString(partial, content, StandardCharsets.US_ASCII);
      try {
        publish(partial, file);
      } catch (FileAlreadyExistsException e) {
        Files.deleteIfExists(partial);
        return read(file);
      }
      String stored = read(file);
      if (!stored.equals(HexFormat.of().formatHex(key))) {
        throw new DatabaseKeyException("The database key could not be stored and read back");
      }
      return stored;
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  /**
   * Puts the complete key file in place without ever replacing one that is there. A move cannot
   * promise that: an atomic move replaces the target on every system (rename on POSIX, MoveFileEx
   * on Windows). A hard link is created whole or not at all and fails when the name is taken; where
   * links are not supported, a plain move refuses an existing target too.
   */
  private static void publish(Path partial, Path file) throws IOException {
    try {
      Files.createLink(file, partial);
    } catch (FileAlreadyExistsException e) {
      throw e;
    } catch (UnsupportedOperationException | FileSystemException e) {
      // No hard links on this file system (FAT, some network shares).
      Files.move(partial, file);
      return;
    }
    Files.deleteIfExists(partial);
  }

  private static boolean posix(Path path) throws IOException {
    return Files.getFileStore(path).supportsFileAttributeView("posix");
  }

  private static void createPrivateDirectory(Path directory) throws IOException {
    if (Files.isSymbolicLink(directory)) {
      throw new IOException("The keys directory must not be a symbolic link: " + directory);
    }
    Files.createDirectories(directory);
    if (posix(directory)) {
      Files.setPosixFilePermissions(directory, OWNER_DIRECTORY);
    }
  }

  private static void createPrivateFile(Path file) throws IOException {
    if (posix(file.getParent())) {
      FileAttribute<Set<PosixFilePermission>> ownerOnly =
          PosixFilePermissions.asFileAttribute(OWNER_FILE);
      Files.createFile(file, ownerOnly);
    } else {
      Files.createFile(file);
    }
  }
}
