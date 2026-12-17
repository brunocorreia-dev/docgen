package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyStore.StoredKey;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.h2.tools.ChangeFileEncryption;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A key kept in a file moves to the system vault with a new key, and an interrupted move is
 * finished or undone on the next start (ADR 0009, item 6).
 */
class KeyToVaultTest {

  private static final String MARKER = "MARCADOR-COFRE-41d2";
  private static final String COPY = "before-new-key.tmp";

  @TempDir Path temp;

  private final FakeVault vault = new FakeVault();
  private final UUID projectId = UUID.randomUUID();
  private DataDirectory data;
  private Path database;
  private Path backup;
  private StoredKey old;

  /** A database of a release that kept its key in a file, with a migration backup. */
  @BeforeEach
  void aDatabaseWithItsKeyInAFile() throws Exception {
    Path root = temp.resolve("data");
    try (BackendContext backend = BackendContext.start(root)) {
      backend
          .bean(JdbcTemplate.class)
          .update(
              "INSERT INTO project (id, name, repository_path, repository_write_allowed,"
                  + " created_at, updated_at, version) VALUES (?, ?, ?, FALSE,"
                  + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)",
              projectId,
              MARKER,
              Files.createDirectories(temp.resolve("repo")).toRealPath().toString());
    }
    data = DataDirectory.ensureCreated(root);
    database = DatabaseSettings.databaseFile(data);
    // The backend sealed its key the way this system does (DPAPI on Windows): put the database
    // under a key kept in a file, as a release before the vault left it on Linux and macOS.
    StoredKey made = DatabaseKeyStore.forPlatform(data).loadOrCreate();
    Files.delete(data.keysDirectory().resolve(DatabaseKeyStore.FILE_NAME));
    old = withoutVault().loadOrCreate();
    reEncrypt(made, old.hex());
    assertThat(old.protection()).isEqualTo(KeyProtection.FILE);
    assertThat(projectName(old)).isEqualTo(MARKER);
    backup = Files.createDirectories(data.backupsDirectory()).resolve("docgen-old-v1.zip");
    Files.writeString(backup, "made with the old key");
  }

  @Test
  void aKeyKeptInAFileMovesToTheVaultWithANewKey() throws Exception {
    StoredKey key = DatabaseEncryption.prepare(data, keys());

    assertThat(key.protection()).isEqualTo(KeyProtection.SECRET_SERVICE);
    assertThat(key.hex()).isNotEqualTo(old.hex());
    assertThat(projectName(key)).isEqualTo(MARKER);
    assertThatThrownBy(() -> projectName(old)).isInstanceOf(SQLException.class);
    assertThat(keys().loadOrCreate()).isEqualTo(key);
    assertThat(vault.items()).hasSize(1);
    assertThat(backup).doesNotExist();
    assertOnlyTheDatabaseAndTheKeyAreLeft();
  }

  @Test
  void withoutAUsableVaultTheKeyStaysInItsFile() throws Exception {
    vault.makeUnusable(true);

    StoredKey key = DatabaseEncryption.prepare(data, keys());

    assertThat(key).isEqualTo(old);
    assertThat(projectName(key)).isEqualTo(MARKER);
    assertThat(backup).exists();
    vault.makeUnusable(false);
    assertThat(vault.items()).isEmpty();
    assertOnlyTheDatabaseAndTheKeyAreLeft();
  }

  @Test
  void aMoveStoppedBeforeTheDatabaseWasTouchedStartsAgain() throws Exception {
    keys().createNext();

    StoredKey key = DatabaseEncryption.prepare(data, keys());

    assertThat(key.protection()).isEqualTo(KeyProtection.SECRET_SERVICE);
    assertThat(projectName(key)).isEqualTo(MARKER);
    assertThat(vault.items()).hasSize(1);
    assertOnlyTheDatabaseAndTheKeyAreLeft();
  }

  @Test
  void aMoveStoppedAfterTheDatabaseWasReEncryptedIsFinished() throws Exception {
    StoredKey next = keys().createNext();
    Files.copy(database, database.resolveSibling(COPY));
    reEncrypt(old, next.hex());

    StoredKey key = DatabaseEncryption.prepare(data, keys());

    assertThat(key).isEqualTo(next);
    assertThat(projectName(key)).isEqualTo(MARKER);
    assertThat(backup).doesNotExist();
    assertThat(vault.items()).hasSize(1);
    assertOnlyTheDatabaseAndTheKeyAreLeft();
  }

  @Test
  void aMoveStoppedWhileTheDatabaseFileWasAwayStartsAgainFromTheCopy() throws Exception {
    keys().createNext();
    // H2 had removed the old file and not yet put the re-encrypted one in its place.
    Files.move(database, database.resolveSibling(COPY));
    Files.writeString(database.resolveSibling("temp.db"), "partly written");

    StoredKey key = DatabaseEncryption.prepare(data, keys());

    assertThat(key.protection()).isEqualTo(KeyProtection.SECRET_SERVICE);
    assertThat(projectName(key)).isEqualTo(MARKER);
    assertThat(vault.items()).hasSize(1);
    assertOnlyTheDatabaseAndTheKeyAreLeft();
  }

  @Test
  void aCopyLeftAfterTheKeyWasReplacedIsRemoved() throws Exception {
    StoredKey key = DatabaseEncryption.prepare(data, keys());
    Files.writeString(database.resolveSibling(COPY), "made with the old key");
    Files.writeString(backup, "made with the old key");

    assertThat(DatabaseEncryption.prepare(data, keys())).isEqualTo(key);

    assertThat(backup).doesNotExist();
    assertOnlyTheDatabaseAndTheKeyAreLeft();
  }

  @Test
  void whenNeitherKeyOpensTheDatabaseNothingIsDeleted() throws Exception {
    keys().createNext();
    byte[] other = new byte[DatabaseKeyStore.KEY_BYTES];
    other[0] = 1;
    reEncrypt(old, HexFormat.of().formatHex(other));
    byte[] before = Files.readAllBytes(database);
    Path keyFile = data.keysDirectory().resolve(DatabaseKeyStore.FILE_NAME);
    byte[] keyBefore = Files.readAllBytes(keyFile);

    assertThatThrownBy(() -> DatabaseEncryption.prepare(data, keys()))
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("Nothing was changed or deleted");

    assertThat(Files.readAllBytes(database)).isEqualTo(before);
    assertThat(Files.readAllBytes(keyFile)).isEqualTo(keyBefore);
    assertThat(keys().hasNext()).isTrue();
    assertThat(vault.items()).hasSize(1);
    assertThat(backup).exists();
  }

  private DatabaseKeyStore keys() {
    return new DatabaseKeyStore(data.keysDirectory(), OperatingSystem.LINUX, Optional.of(vault));
  }

  private DatabaseKeyStore withoutVault() {
    return new DatabaseKeyStore(data.keysDirectory(), OperatingSystem.LINUX, Optional.empty());
  }

  private void reEncrypt(StoredKey from, String to) throws SQLException {
    ChangeFileEncryption.execute(
        data.databaseDirectory().toString(),
        DatabaseSettings.DATABASE_NAME,
        "AES",
        from.hex().toCharArray(),
        to.toCharArray(),
        true);
  }

  private String projectName(StoredKey key) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(
                DatabaseSettings.jdbcUrl(data) + ";IFEXISTS=TRUE",
                DatabaseSettings.USER,
                DatabaseSettings.password(key.hex()));
        PreparedStatement query =
            connection.prepareStatement("SELECT name FROM project WHERE id = ?")) {
      query.setObject(1, projectId);
      try (ResultSet result = query.executeQuery()) {
        result.next();
        return result.getString(1);
      }
    }
  }

  private void assertOnlyTheDatabaseAndTheKeyAreLeft() throws Exception {
    try (var files = Files.list(data.databaseDirectory())) {
      assertThat(files.map(path -> path.getFileName().toString()))
          .containsExactly(database.getFileName().toString());
    }
    try (var files = Files.list(data.keysDirectory())) {
      assertThat(files.map(path -> path.getFileName().toString()))
          .containsExactly(DatabaseKeyStore.FILE_NAME);
    }
  }
}
