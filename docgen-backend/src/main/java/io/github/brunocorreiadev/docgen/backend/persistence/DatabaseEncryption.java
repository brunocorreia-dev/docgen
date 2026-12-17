package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.h2.tools.ChangeFileEncryption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Prepares the encrypted database before Spring opens it (ADR 0008, ADR 0009).
 *
 * <ol>
 *   <li>Loads the key, or creates one on first start.
 *   <li>Converts a database left by a release without encryption, after a safety copy that is put
 *       back if anything fails. Once the conversion is checked, the copy and the migration backups
 *       taken before it (plaintext copies) are deleted.
 *   <li>Opens the database once with the key, so a wrong key stops the start with a clear message
 *       instead of a pool error.
 *   <li>Moves a key kept in a file to the system vault, with a new key: the database is
 *       re-encrypted, and the copies made with the old key are deleted (ADR 0009, item 6).
 * </ol>
 *
 * <p>Nothing is ever deleted when the key does not open the database, and no key is created for an
 * encrypted database whose key file is missing. A conversion or a change of key that was
 * interrupted is finished or undone on the next start.
 */
public final class DatabaseEncryption {

  /** First bytes of an H2 file encrypted with {@code CIPHER=AES}. */
  private static final byte[] ENCRYPTED_HEADER = "H2encrypt\n".getBytes(StandardCharsets.US_ASCII);

  private static final String SAFETY_COPY = "plaintext-before-encryption.tmp";

  /** The database, still encrypted with the old key, while its key changes. */
  private static final String REKEY_COPY = "before-new-key.tmp";

  /** Where {@link ChangeFileEncryption} writes the re-encrypted file before it replaces the old. */
  private static final String H2_TEMP = "temp.db";

  private static final Logger log = LoggerFactory.getLogger(DatabaseEncryption.class);

  private DatabaseEncryption() {}

  /**
   * @return the key (file password) that opens the database, and how it is protected
   * @throws DatabaseKeyException when the key is unreadable or does not open the database
   */
  public static DatabaseKeyStore.StoredKey prepare(DataDirectory dataDirectory) {
    return prepare(dataDirectory, DatabaseKeyStore.forPlatform(dataDirectory));
  }

  static DatabaseKeyStore.StoredKey prepare(DataDirectory dataDirectory, DatabaseKeyStore keys) {
    Path directory = dataDirectory.databaseDirectory();
    Path file = DatabaseSettings.databaseFile(dataDirectory);
    try {
      if (!keys.exists() && Files.exists(file, LinkOption.NOFOLLOW_LINKS) && isEncrypted(file)) {
        // A new key could never open it, and would hide which key is missing.
        throw new DatabaseKeyException(
            "The database in "
                + directory
                + " is encrypted, but its key file "
                + DatabaseKeyStore.FILE_NAME
                + " is missing from "
                + dataDirectory.keysDirectory()
                + ". Put the key file back from the same backup as the database. Nothing was"
                + " changed or deleted.");
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read the database file", e);
    }
    DatabaseKeyStore.StoredKey key = keys.loadOrCreate();
    try {
      // A trace file of the plaintext era may hold SQL text; tracing to file is now off.
      Files.deleteIfExists(directory.resolve(DatabaseSettings.DATABASE_NAME + ".trace.db"));
      finishInterruptedConversion(dataDirectory, key.hex());
      if (Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !isEncrypted(file)) {
        convert(dataDirectory, key.hex());
      }
      key = finishInterruptedRekey(dataDirectory, keys, key);
      if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
        verifyOpens(dataDirectory, key.hex());
      }
      if (keys.canMoveToVault(key)) {
        key = moveToVault(dataDirectory, keys, key);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Could not prepare the encrypted database", e);
    }
    if (key.protection() == KeyProtection.FILE) {
      log.warn(
          "The database key is protected only by the permissions of its file: a copy of the data"
              + " directory opens the database (ADR 0009).");
    }
    return key;
  }

  /**
   * Re-encrypts the database with a new key sealed by the system vault, then replaces the key file
   * (ADR 0009, item 6). If the vault cannot be used, or anything fails, the database and the key
   * stay as they were, and the next start tries again.
   */
  private static DatabaseKeyStore.StoredKey moveToVault(
      DataDirectory dataDirectory, DatabaseKeyStore keys, DatabaseKeyStore.StoredKey old)
      throws IOException {
    DatabaseKeyStore.StoredKey next;
    try {
      next = keys.createNext();
    } catch (VaultException e) {
      log.warn("The system vault cannot take the database key now: {}", e.getMessage());
      return old;
    }
    Path directory = dataDirectory.databaseDirectory();
    Path file = DatabaseSettings.databaseFile(dataDirectory);
    Path copy = directory.resolve(REKEY_COPY);
    if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
      log.info(
          "Moving the database key to the system vault ({}): the database is re-encrypted with a"
              + " new key",
          next.protection().id());
      Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
      try {
        ChangeFileEncryption.execute(
            directory.toString(),
            DatabaseSettings.DATABASE_NAME,
            "AES",
            old.hex().toCharArray(),
            next.hex().toCharArray(),
            true);
        verifyOpens(dataDirectory, next.hex());
      } catch (SQLException | RuntimeException e) {
        Files.move(copy, file, StandardCopyOption.REPLACE_EXISTING);
        Files.deleteIfExists(directory.resolve(H2_TEMP));
        keys.discardNext();
        log.warn(
            "Could not re-encrypt the database with a key sealed by the system vault; it was left"
                + " as it was: {}",
            e.toString());
        return old;
      }
    }
    keys.replaceWithNext();
    Files.deleteIfExists(copy);
    int removed = deleteMigrationBackups(dataDirectory.backupsDirectory());
    log.info(
        "The database key is now sealed by the system vault; {} backup(s) made with the old key"
            + " removed",
        removed);
    return next;
  }

  /**
   * A next key left by a change of key that DocGen did not see through. Which key opens the
   * database tells how far it went:
   *
   * <ul>
   *   <li>no database: H2 removed the old file before putting the new one in place, and the copy is
   *       put back; or there was no database to re-encrypt. Either way the next key is dropped, and
   *       the next start tries again;
   *   <li>the current key opens it: the change never happened; the next key is dropped;
   *   <li>the next key opens it: the change was done; the next key takes over and the copies made
   *       with the old key are deleted.
   * </ul>
   *
   * <p>A copy without a next key is the last step left undone: it is deleted once the key is known
   * to open the database. When neither key opens it, the start stops and nothing is deleted.
   */
  private static DatabaseKeyStore.StoredKey finishInterruptedRekey(
      DataDirectory dataDirectory, DatabaseKeyStore keys, DatabaseKeyStore.StoredKey current)
      throws IOException {
    Path directory = dataDirectory.databaseDirectory();
    Path file = DatabaseSettings.databaseFile(dataDirectory);
    Path copy = directory.resolve(REKEY_COPY);
    boolean hasCopy = Files.exists(copy, LinkOption.NOFOLLOW_LINKS);
    if (!keys.hasNext()) {
      if (hasCopy) {
        verifyOpens(dataDirectory, current.hex());
        finishRekey(dataDirectory, copy);
      }
      return current;
    }
    log.warn("Finishing a change of the database key that was interrupted");
    if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
      if (hasCopy) {
        Files.move(copy, file);
        Files.deleteIfExists(directory.resolve(H2_TEMP));
      }
      keys.discardNext();
      return current;
    }
    if (opens(dataDirectory, current.hex())) {
      Files.deleteIfExists(copy);
      Files.deleteIfExists(directory.resolve(H2_TEMP));
      keys.discardNext();
      return current;
    }
    DatabaseKeyStore.StoredKey next = keys.readNext().orElseThrow();
    if (opens(dataDirectory, next.hex())) {
      keys.replaceWithNext();
      finishRekey(dataDirectory, copy);
      return next;
    }
    throw new DatabaseKeyException(
        "Neither the database key nor the key it was being changed to opens the database in "
            + directory
            + ". Nothing was changed or deleted.");
  }

  private static void finishRekey(DataDirectory dataDirectory, Path copy) throws IOException {
    Files.deleteIfExists(copy);
    int removed = deleteMigrationBackups(dataDirectory.backupsDirectory());
    log.info("Change of key finished; {} backup(s) made with the old key removed", removed);
  }

  /**
   * A safety copy left by a conversion that DocGen did not see through (the process was killed or
   * the machine stopped). H2 writes the encrypted database to a new file and only then replaces the
   * old one, so the state of the database file tells how far it went:
   *
   * <ul>
   *   <li>plaintext: the conversion never replaced it; the copy, possibly incomplete, is dropped
   *       and the conversion starts again;
   *   <li>missing: H2 removed the old file but did not put the new one in place; the copy, taken
   *       whole before H2 started, is put back and converted again;
   *   <li>encrypted and opened by the key: the conversion was done; the plaintext copy and the
   *       plaintext migration backups are removed, as after a conversion that ends normally.
   * </ul>
   *
   * <p>An encrypted file the key does not open stops the start and keeps the copy.
   */
  private static void finishInterruptedConversion(DataDirectory dataDirectory, String key)
      throws IOException {
    Path file = DatabaseSettings.databaseFile(dataDirectory);
    Path safetyCopy = dataDirectory.databaseDirectory().resolve(SAFETY_COPY);
    if (!Files.exists(safetyCopy, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
      log.warn("Restoring the database copy left by an interrupted encryption");
      Files.move(safetyCopy, file);
    } else if (!isEncrypted(file)) {
      log.warn("Removing the copy left by an encryption that never started");
      Files.delete(safetyCopy);
    } else {
      verifyOpens(dataDirectory, key);
      Files.delete(safetyCopy);
      int removed = deleteMigrationBackups(dataDirectory.backupsDirectory());
      log.info("Finished an interrupted encryption; {} plaintext backup(s) removed", removed);
    }
  }

  /** True when the file starts with H2's encryption header. */
  public static boolean isEncrypted(Path databaseFile) throws IOException {
    try (InputStream in = Files.newInputStream(databaseFile)) {
      return Arrays.equals(in.readNBytes(ENCRYPTED_HEADER.length), ENCRYPTED_HEADER);
    }
  }

  private static void convert(DataDirectory dataDirectory, String key) throws IOException {
    Path directory = dataDirectory.databaseDirectory();
    Path file = DatabaseSettings.databaseFile(dataDirectory);
    Path safetyCopy = directory.resolve(SAFETY_COPY);
    log.info("Encrypting the database left by a previous release");
    Files.copy(file, safetyCopy, StandardCopyOption.REPLACE_EXISTING);
    try {
      ChangeFileEncryption.execute(
          directory.toString(),
          DatabaseSettings.DATABASE_NAME,
          "AES",
          null,
          key.toCharArray(),
          true);
      if (!isEncrypted(file)) {
        throw new IllegalStateException("The database file is still not encrypted");
      }
      verifyOpens(dataDirectory, key);
    } catch (SQLException | RuntimeException | IOException e) {
      Files.move(safetyCopy, file, StandardCopyOption.REPLACE_EXISTING);
      throw new IllegalStateException("Could not encrypt the database; it was left as it was", e);
    }
    Files.delete(safetyCopy);
    int removed = deleteMigrationBackups(dataDirectory.backupsDirectory());
    log.info("Database encrypted; {} plaintext backup(s) removed", removed);
  }

  /**
   * Deletes the migration backups. Those taken before encryption are plaintext copies of the
   * database; those taken before a change of key open only with a key that no longer exists.
   */
  private static int deleteMigrationBackups(Path backups) throws IOException {
    if (!Files.isDirectory(backups, LinkOption.NOFOLLOW_LINKS)) {
      return 0;
    }
    List<Path> plaintext;
    try (Stream<Path> files = Files.list(backups)) {
      plaintext =
          files
              .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
              .filter(path -> {
                String name = path.getFileName().toString();
                return name.startsWith(MigrationBackup.PREFIX)
                    && name.endsWith(MigrationBackup.SUFFIX);
              })
              .toList();
    }
    for (Path backup : plaintext) {
      Files.delete(backup);
    }
    return plaintext.size();
  }

  private static boolean opens(DataDirectory dataDirectory, String key) {
    try {
      verifyOpens(dataDirectory, key);
      return true;
    } catch (DatabaseKeyException e) {
      return false;
    }
  }

  private static void verifyOpens(DataDirectory dataDirectory, String key) {
    try (Connection connection =
            DriverManager.getConnection(
                DatabaseSettings.jdbcUrl(dataDirectory) + ";IFEXISTS=TRUE",
                DatabaseSettings.USER,
                DatabaseSettings.password(key));
        Statement statement = connection.createStatement()) {
      statement.execute("SELECT 1");
    } catch (SQLException e) {
      throw new DatabaseKeyException(
          "The database key does not open the database in "
              + dataDirectory.databaseDirectory()
              + ". Nothing was changed or deleted.",
          e);
    }
  }
}
