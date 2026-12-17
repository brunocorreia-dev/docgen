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
 * Prepares the encrypted database before Spring opens it (ADR 0008).
 *
 * <ol>
 *   <li>Loads the key, or creates one on first start.
 *   <li>Converts a database left by a release without encryption, after a safety copy that is put
 *       back if anything fails. Once the conversion is checked, the copy and the migration backups
 *       taken before it (plaintext copies) are deleted.
 *   <li>Opens the database once with the key, so a wrong key stops the start with a clear message
 *       instead of a pool error.
 * </ol>
 *
 * <p>Nothing is ever deleted when the key does not open the database, and no key is created for an
 * encrypted database whose key file is missing.
 */
public final class DatabaseEncryption {

  /** First bytes of an H2 file encrypted with {@code CIPHER=AES}. */
  private static final byte[] ENCRYPTED_HEADER = "H2encrypt\n".getBytes(StandardCharsets.US_ASCII);

  private static final String SAFETY_COPY = "plaintext-before-encryption.tmp";
  private static final Logger log = LoggerFactory.getLogger(DatabaseEncryption.class);

  private DatabaseEncryption() {}

  /**
   * @return the key (file password) that opens the database
   * @throws DatabaseKeyException when the key is unreadable or does not open the database
   */
  public static String prepare(DataDirectory dataDirectory) {
    Path directory = dataDirectory.databaseDirectory();
    Path file = DatabaseSettings.databaseFile(dataDirectory);
    DatabaseKeyStore keys = DatabaseKeyStore.forPlatform(dataDirectory);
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
    String key = keys.loadOrCreate();
    try {
      // A trace file of the plaintext era may hold SQL text; tracing to file is now off.
      Files.deleteIfExists(directory.resolve(DatabaseSettings.DATABASE_NAME + ".trace.db"));
      finishInterruptedConversion(dataDirectory, key);
      if (Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !isEncrypted(file)) {
        convert(dataDirectory, key);
      }
      if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
        verifyOpens(dataDirectory, key);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Could not prepare the encrypted database", e);
    }
    return key;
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
      int removed = deletePlaintextBackups(dataDirectory.backupsDirectory());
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
    int removed = deletePlaintextBackups(dataDirectory.backupsDirectory());
    log.info("Database encrypted; {} plaintext backup(s) removed", removed);
  }

  /** Migration backups taken before encryption are plaintext copies of the database. */
  private static int deletePlaintextBackups(Path backups) throws IOException {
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
