package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyStore.StoredKey;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The database key sealed by a key kept in the system vault (ADR 0009), with a vault in memory. */
class VaultedKeyStoreTest {

  @TempDir Path temp;

  private final FakeVault vault = new FakeVault();

  @Test
  void withAVaultTheKeyIsSealedByAKeyKeptInTheVault() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));

    StoredKey key = store(data).loadOrCreate();

    assertThat(key.protection()).isEqualTo(KeyProtection.SECRET_SERVICE);
    assertThat(store(data).loadOrCreate().hex()).isEqualTo(key.hex());
    List<String> lines = Files.readAllLines(keyFile(data));
    assertThat(lines.get(1)).isEqualTo("protector=secret-service");
    assertThat(lines.get(2)).matches("item=[0-9a-f-]{36}");
    assertThat(vault.items()).containsOnlyKeys("database-key/" + lines.get(2).substring(5));
    String content = Files.readString(keyFile(data), StandardCharsets.ISO_8859_1);
    byte[] raw = HexFormat.of().parseHex(key.hex());
    assertThat(content)
        .doesNotContain(key.hex())
        .doesNotContain(Base64.getEncoder().encodeToString(raw));
    assertThat(key.toString()).doesNotContain(key.hex());
  }

  @Test
  void withoutAUsableVaultTheKeyIsKeptInAFileAndNothingIsLeftInTheVault() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    vault.makeUnusable(true);

    StoredKey key = store(data).loadOrCreate();

    assertThat(key.protection()).isEqualTo(KeyProtection.FILE);
    assertThat(Files.readAllLines(keyFile(data)).get(1)).isEqualTo("protector=file");
    vault.makeUnusable(false);
    assertThat(vault.items()).isEmpty();
    assertThat(store(data).canMoveToVault(key)).isTrue();
  }

  @Test
  void aKeySealedByTheVaultIsNeverReadWithoutItNorReplaced() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    store(data).loadOrCreate();
    byte[] before = Files.readAllBytes(keyFile(data));

    vault.makeUnusable(true);
    assertThatThrownBy(() -> store(data).loadOrCreate())
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("cannot be used now")
        .hasMessageContaining("Nothing was changed or deleted");
    vault.makeUnusable(false);
    vault.clear();
    assertThatThrownBy(() -> store(data).loadOrCreate())
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("has no item");

    assertThat(Files.readAllBytes(keyFile(data))).isEqualTo(before);
    assertThat(vault.items()).isEmpty();
  }

  @Test
  void aKeyFileWithTheItemOfAnotherIsRefused() throws Exception {
    DataDirectory first = DataDirectory.ensureCreated(temp.resolve("first"));
    DataDirectory second = DataDirectory.ensureCreated(temp.resolve("second"));
    store(first).loadOrCreate();
    store(second).loadOrCreate();
    List<String> lines = Files.readAllLines(keyFile(first));
    String otherItem = Files.readAllLines(keyFile(second)).get(2);
    Files.writeString(
        keyFile(first),
        lines.get(0) + "\n" + lines.get(1) + "\n" + otherItem + "\n" + lines.get(3));

    assertThatThrownBy(() -> store(first).loadOrCreate())
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("altered");
  }

  @Test
  void aKeySealedByTheVaultIsRefusedWhenTheVaultIsTurnedOff() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    store(data).loadOrCreate();

    DatabaseKeyStore withoutVault =
        new DatabaseKeyStore(data.keysDirectory(), OperatingSystem.LINUX, Optional.empty());
    assertThatThrownBy(withoutVault::loadOrCreate)
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining(DatabaseKeyStore.VAULT_PROPERTY);
  }

  @Test
  void aKeyFromTheKeychainOfAMacIsRefusedOnLinux() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    Files.createDirectories(data.keysDirectory());
    Files.writeString(
        keyFile(data),
        DatabaseKeyStore.HEADER
            + "\nprotector=keychain\nitem=00000000-0000-0000-0000-000000000000\nAAAA\n");

    assertThatThrownBy(() -> store(data).loadOrCreate())
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("keychain")
        .hasMessageContaining("another system");
  }

  @Test
  void theNextKeyReplacesOnlyAKeyKeptInAFile() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    vault.makeUnusable(true);
    StoredKey old = store(data).loadOrCreate();
    vault.makeUnusable(false);
    DatabaseKeyStore keys = store(data);

    StoredKey next = keys.createNext();

    assertThat(next.protection()).isEqualTo(KeyProtection.SECRET_SERVICE);
    assertThat(next.hex()).isNotEqualTo(old.hex());
    assertThat(keys.hasNext()).isTrue();
    assertThat(keys.readNext()).contains(next);
    assertThat(keys.loadOrCreate()).isEqualTo(old);

    keys.replaceWithNext();

    assertThat(keys.hasNext()).isFalse();
    assertThat(keys.loadOrCreate()).isEqualTo(next);
    keys.createNext();
    assertThatThrownBy(keys::replaceWithNext)
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("Only a key kept in a file");
    assertThat(keys.loadOrCreate()).isEqualTo(next);
  }

  @Test
  void discardingTheNextKeyRemovesItsVaultItemAndKeepsTheKey() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    vault.makeUnusable(true);
    StoredKey old = store(data).loadOrCreate();
    vault.makeUnusable(false);
    DatabaseKeyStore keys = store(data);
    keys.createNext();
    assertThat(vault.items()).hasSize(1);

    keys.discardNext();

    assertThat(vault.items()).isEmpty();
    assertThat(keys.hasNext()).isFalse();
    assertThat(keys.loadOrCreate()).isEqualTo(old);
  }

  @Test
  void discardingANextKeyNeverRemovesTheItemOfTheKey() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    StoredKey key = store(data).loadOrCreate();
    // A next key that names the item of the key, as a damaged or crafted file could.
    Files.copy(keyFile(data), data.keysDirectory().resolve(DatabaseKeyStore.NEXT_FILE_NAME));

    store(data).discardNext();

    assertThat(vault.items()).hasSize(1);
    assertThat(store(data).loadOrCreate()).isEqualTo(key);
  }

  @Test
  void aNextKeyIsNeverCreatedWithoutAUsableVault() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    vault.makeUnusable(true);
    DatabaseKeyStore keys = store(data);
    keys.loadOrCreate();

    assertThatThrownBy(keys::createNext).isInstanceOf(VaultException.class);

    assertThat(keys.hasNext()).isFalse();
    try (var files = Files.list(data.keysDirectory())) {
      assertThat(files.map(path -> path.getFileName().toString()))
          .containsExactly(DatabaseKeyStore.FILE_NAME);
    }
  }

  @Test
  void creatingAKeyWhereOneAppearedLeavesNoItemBehind() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    DatabaseKeyStore keys = store(data);
    StoredKey first = keys.loadOrCreate();

    // As when another start stored its key between the check and the creation.
    StoredKey second = keys.create(keyFile(data));

    assertThat(second).isEqualTo(first);
    assertThat(vault.items()).hasSize(1);
  }

  private DatabaseKeyStore store(DataDirectory data) {
    return new DatabaseKeyStore(data.keysDirectory(), OperatingSystem.LINUX, Optional.of(vault));
  }

  private static Path keyFile(DataDirectory data) {
    return data.keysDirectory().resolve(DatabaseKeyStore.FILE_NAME);
  }
}
