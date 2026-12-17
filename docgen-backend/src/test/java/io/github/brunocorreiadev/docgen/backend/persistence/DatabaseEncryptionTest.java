package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The database is encrypted on disk, and a database from a release without encryption is converted.
 */
class DatabaseEncryptionTest {

  private static final String MARKER = "MARCADOR-CONFIDENCIAL-7f3a9c";

  @TempDir Path temp;

  @Test
  void aNewDatabaseIsEncryptedOnDiskAndReadableAfterRestart() throws Exception {
    Path data = temp.resolve("data");
    UUID projectId = UUID.randomUUID();
    Path repo = Files.createDirectories(temp.resolve("repo")).toRealPath();
    try (BackendContext backend = BackendContext.start(data)) {
      insertProject(backend.bean(JdbcTemplate.class), projectId, repo);
    }

    Path file = data.resolve("database").resolve("docgen.mv.db");
    assertThat(DatabaseEncryption.isEncrypted(file)).isTrue();
    assertThat(contains(Files.readAllBytes(file), MARKER)).isFalse();
    assertThat(data.resolve("keys").resolve(DatabaseKeyStore.FILE_NAME)).isRegularFile();
    assertThat(data.resolve("database").resolve("docgen.trace.db")).doesNotExist();

    try (BackendContext backend = BackendContext.start(data)) {
      assertThat(
              backend
                  .bean(JdbcTemplate.class)
                  .queryForObject("SELECT name FROM project WHERE id = ?", String.class, projectId))
          .isEqualTo(MARKER);
    }
  }

  @Test
  void aPlaintextDatabaseIsConvertedAndItsPlaintextBackupsAreRemoved() throws Exception {
    Path data = temp.resolve("data");
    DataDirectory directory = DataDirectory.ensureCreated(data);
    UUID projectId = UUID.randomUUID();
    Path repo = Files.createDirectories(temp.resolve("repo")).toRealPath();
    createPlaintextDatabase(directory, projectId, repo);
    Path oldBackup =
        Files.createDirectories(directory.backupsDirectory()).resolve("docgen-old-v1.zip");
    writePlaintextZip(oldBackup);
    Path file = directory.databaseDirectory().resolve("docgen.mv.db");
    assertThat(DatabaseEncryption.isEncrypted(file)).isFalse();
    // Control: in the clear, the marker is visible in the file, so its absence later means
    // something.
    assertThat(contains(Files.readAllBytes(file), MARKER)).isTrue();

    try (BackendContext backend = BackendContext.start(data)) {
      assertThat(
              backend
                  .bean(JdbcTemplate.class)
                  .queryForObject("SELECT name FROM project WHERE id = ?", String.class, projectId))
          .isEqualTo(MARKER);
    }

    assertThat(DatabaseEncryption.isEncrypted(file)).isTrue();
    assertThat(contains(Files.readAllBytes(file), MARKER)).isFalse();
    assertThat(oldBackup).doesNotExist();
    try (var leftovers = Files.list(directory.databaseDirectory())) {
      assertThat(leftovers.map(path -> path.getFileName().toString()))
          .containsExactly("docgen.mv.db");
    }
    // The backup taken before the pending migrations is a copy of the encrypted database.
    try (var backups = Files.list(directory.backupsDirectory())) {
      Path backup = backups.findFirst().orElseThrow();
      assertThat(contains(unzip(backup), MARKER)).isFalse();
    }
  }

  @Test
  void aDatabaseIsNotOpenedWithAnotherKeyAndIsLeftUntouched() throws Exception {
    Path data = temp.resolve("data");
    try (BackendContext backend = BackendContext.start(data)) {
      insertProject(
          backend.bean(JdbcTemplate.class),
          UUID.randomUUID(),
          Files.createDirectories(temp.resolve("repo")).toRealPath());
    }
    Path keyFile = data.resolve("keys").resolve(DatabaseKeyStore.FILE_NAME);
    Files.delete(keyFile);
    DatabaseKeyStore.forPlatform(DataDirectory.ensureCreated(data)).loadOrCreate();
    Path file = data.resolve("database").resolve("docgen.mv.db");
    byte[] before = Files.readAllBytes(file);

    assertThatThrownBy(() -> BackendContext.start(data)).hasStackTraceContaining("database key");
    assertThat(Files.readAllBytes(file)).isEqualTo(before);
  }

  @Test
  void anUnreadableKeyFileStopsTheStartWithoutTouchingTheDatabase() throws Exception {
    Path data = temp.resolve("data");
    try (BackendContext backend = BackendContext.start(data)) {
      // creates the database and the key
    }
    Path keyFile = data.resolve("keys").resolve(DatabaseKeyStore.FILE_NAME);
    Files.writeString(keyFile, "docgen-database-key-v1\nprotector=dpapi\nbm90IGEga2V5\n");
    Path file = data.resolve("database").resolve("docgen.mv.db");
    byte[] before = Files.readAllBytes(file);

    assertThatThrownBy(() -> BackendContext.start(data))
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("database key");
    assertThat(Files.readAllBytes(file)).isEqualTo(before);
  }

  @Test
  void aMissingKeyForAnEncryptedDatabaseStopsTheStartWithoutCreatingAnother() throws Exception {
    Path data = temp.resolve("data");
    try (BackendContext backend = BackendContext.start(data)) {
      // creates the database and the key
    }
    Path keyFile = data.resolve("keys").resolve(DatabaseKeyStore.FILE_NAME);
    Files.delete(keyFile);
    Path file = data.resolve("database").resolve("docgen.mv.db");
    byte[] before = Files.readAllBytes(file);

    assertThatThrownBy(() -> BackendContext.start(data))
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("missing");
    assertThat(keyFile).doesNotExist();
    assertThat(Files.readAllBytes(file)).isEqualTo(before);
  }

  @Test
  void aCopyLeftAfterTheEncryptionWasDoneIsRemoved() throws Exception {
    Path data = temp.resolve("data");
    try (BackendContext backend = BackendContext.start(data)) {
      // creates the encrypted database
    }
    DataDirectory directory = DataDirectory.ensureCreated(data);
    Path copy = directory.databaseDirectory().resolve("plaintext-before-encryption.tmp");
    Files.writeString(copy, MARKER);
    Path oldBackup =
        Files.createDirectories(directory.backupsDirectory()).resolve("docgen-old-v1.zip");
    writePlaintextZip(oldBackup);

    try (BackendContext backend = BackendContext.start(data)) {
      // finishes the interrupted conversion
    }

    assertThat(copy).doesNotExist();
    assertThat(oldBackup).doesNotExist();
  }

  @Test
  void aConversionStoppedAfterTheOldFileWasRemovedStartsAgainFromTheCopy() throws Exception {
    Path data = temp.resolve("data");
    DataDirectory directory = DataDirectory.ensureCreated(data);
    UUID projectId = UUID.randomUUID();
    createPlaintextDatabase(
        directory, projectId, Files.createDirectories(temp.resolve("repo")).toRealPath());
    Path file = directory.databaseDirectory().resolve("docgen.mv.db");
    Path copy = directory.databaseDirectory().resolve("plaintext-before-encryption.tmp");
    Files.move(file, copy);

    assertProjectIsThere(data, projectId);

    assertThat(DatabaseEncryption.isEncrypted(file)).isTrue();
    assertThat(copy).doesNotExist();
  }

  @Test
  void aConversionStoppedBeforeTheFileWasReplacedDropsTheCopyAndStartsAgain() throws Exception {
    Path data = temp.resolve("data");
    DataDirectory directory = DataDirectory.ensureCreated(data);
    UUID projectId = UUID.randomUUID();
    createPlaintextDatabase(
        directory, projectId, Files.createDirectories(temp.resolve("repo")).toRealPath());
    Path file = directory.databaseDirectory().resolve("docgen.mv.db");
    Path copy = directory.databaseDirectory().resolve("plaintext-before-encryption.tmp");
    // The copy was cut short: it must not replace the whole file.
    Files.write(copy, java.util.Arrays.copyOf(Files.readAllBytes(file), 100));

    assertProjectIsThere(data, projectId);

    assertThat(DatabaseEncryption.isEncrypted(file)).isTrue();
    assertThat(copy).doesNotExist();
  }

  private static void assertProjectIsThere(Path data, UUID projectId) throws IOException {
    try (BackendContext backend = BackendContext.start(data)) {
      assertThat(
              backend
                  .bean(JdbcTemplate.class)
                  .queryForObject("SELECT name FROM project WHERE id = ?", String.class, projectId))
          .isEqualTo(MARKER);
    }
  }

  /** A database as a release without encryption left it. */
  private static void createPlaintextDatabase(DataDirectory directory, UUID projectId, Path repo) {
    JdbcDataSource previous = new JdbcDataSource();
    previous.setURL(DatabaseSettings.unencryptedJdbcUrl(directory));
    previous.setUser("sa");
    Flyway.configure()
        .dataSource(previous)
        .locations("classpath:db/migration")
        .target("1")
        .load()
        .migrate();
    JdbcTemplate jdbc = new JdbcTemplate(previous);
    insertProject(jdbc, projectId, repo);
    jdbc.execute("SHUTDOWN");
  }

  private static void insertProject(JdbcTemplate jdbc, UUID id, Path repo) {
    jdbc.update(
        "INSERT INTO project (id, name, repository_path, repository_write_allowed, created_at,"
            + " updated_at, version) VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP,"
            + " CURRENT_TIMESTAMP, 0)",
        id,
        MARKER,
        repo.toString());
  }

  private static void writePlaintextZip(Path target) throws IOException {
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target))) {
      zip.putNextEntry(new ZipEntry("docgen.mv.db"));
      zip.write(MARKER.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
  }

  private static byte[] unzip(Path zipFile) throws IOException {
    ByteArrayOutputStream all = new ByteArrayOutputStream();
    try (InputStream in = Files.newInputStream(zipFile);
        ZipInputStream zip = new ZipInputStream(in)) {
      while (zip.getNextEntry() != null) {
        zip.transferTo(all);
      }
    }
    return all.toByteArray();
  }

  static boolean contains(byte[] haystack, String needle) {
    byte[] utf8 = needle.getBytes(StandardCharsets.UTF_8);
    byte[] utf16 = needle.getBytes(StandardCharsets.UTF_16BE);
    return indexOf(haystack, utf8) >= 0 || indexOf(haystack, utf16) >= 0;
  }

  private static int indexOf(byte[] haystack, byte[] needle) {
    outer:
    for (int i = 0; i <= haystack.length - needle.length; i++) {
      for (int j = 0; j < needle.length; j++) {
        if (haystack[i + j] != needle[j]) {
          continue outer;
        }
      }
      return i;
    }
    return -1;
  }
}
