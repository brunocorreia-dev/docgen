package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyStore.StoredKey;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The real vault of the system: the macOS Keychain or the Linux Secret Service (ADR 0009).
 *
 * <p>Runs only with {@code DOCGEN_VAULT_TESTS=1}, which CI sets on macOS (a temporary keychain) and
 * on Linux (GNOME Keyring in a session bus of its own), so a local build never writes to the
 * developer's keychain or keyring. Every item it creates is removed.
 */
class SystemVaultTest {

  @TempDir Path temp;

  private SecretVault vault;
  private final List<String> accounts = new ArrayList<>();

  @BeforeEach
  void requireTheVaultTests() {
    assumeTrue(
        "1".equals(System.getenv("DOCGEN_VAULT_TESTS")),
        "set DOCGEN_VAULT_TESTS=1 to test the system vault");
    vault = SecretVault.forSystem(OperatingSystem.current()).orElse(null);
    assumeTrue(vault != null, "this system has no vault (Windows uses DPAPI)");
  }

  @AfterEach
  void removeTheItems() {
    if (vault == null) {
      return;
    }
    for (String account : accounts) {
      vault.delete(account);
    }
  }

  @Test
  void storesFindsAndRemovesAnItem() {
    String account = account();
    byte[] secret = {0, 1, 2, (byte) 0xff, 42};

    assertThat(vault.find(account)).isEmpty();
    vault.add(account, secret);
    assertThat(vault.find(account))
        .hasValueSatisfying(found -> assertThat(found).isEqualTo(secret));

    vault.delete(account);
    assertThat(vault.find(account)).isEmpty();
    vault.delete(account);
  }

  @Test
  void neverReplacesAnItem() {
    String account = account();
    vault.add(account, new byte[] {1});

    assertThatThrownBy(() -> vault.add(account, new byte[] {2})).isInstanceOf(VaultException.class);
    assertThat(vault.find(account))
        .hasValueSatisfying(found -> assertThat(found).containsExactly(1));
  }

  @Test
  void keepsTheKeyOfTheDatabase() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    DatabaseKeyStore keys =
        new DatabaseKeyStore(data.keysDirectory(), OperatingSystem.current(), Optional.of(vault));

    StoredKey key = keys.loadOrCreate();
    String item =
        Files.readAllLines(data.keysDirectory().resolve(DatabaseKeyStore.FILE_NAME))
            .get(2)
            .substring("item=".length());
    accounts.add("database-key/" + item);

    assertThat(key.protection().id()).isEqualTo(vault.id());
    assertThat(
            new DatabaseKeyStore(
                    data.keysDirectory(), OperatingSystem.current(), Optional.of(vault))
                .loadOrCreate())
        .isEqualTo(key);
  }

  /**
   * A command that reads the key twice uses two objects, and nothing refers to the first one any
   * more. JNA would then unload the library, and the next call would never return.
   */
  @Test
  void canBeUsedAgainWhenNothingRefersToTheFirstOne() throws Exception {
    String account = account();
    byte[] secret = {7, 42};
    vault.add(account, secret);

    vault = null;
    for (int i = 0; i < 20; i++) {
      System.gc();
      Thread.sleep(50);
    }
    if (OperatingSystem.current() == OperatingSystem.LINUX) {
      // Asked first because a call to a library that came back does not fail: it waits for ever.
      boolean loaded = Files.readString(Path.of("/proc/self/maps")).contains("libsecret-1.so");
      assertThat(loaded).as("libsecret stays loaded").isTrue();
    }

    vault = SecretVault.forSystem(OperatingSystem.current()).orElseThrow();
    assertThat(vault.find(account))
        .hasValueSatisfying(found -> assertThat(found).isEqualTo(secret));
  }

  private String account() {
    String account = "test/" + UUID.randomUUID();
    accounts.add(account);
    return account;
  }
}
