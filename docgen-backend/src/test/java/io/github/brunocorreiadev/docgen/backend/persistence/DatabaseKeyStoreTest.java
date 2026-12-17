package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatabaseKeyStoreTest {

  @TempDir Path temp;

  @Test
  void createsARandomKeyOnceAndReadsTheSameKeyBack() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    DatabaseKeyStore store = DatabaseKeyStore.forPlatform(data);

    String first = store.loadOrCreate().hex();
    String second = DatabaseKeyStore.forPlatform(data).loadOrCreate().hex();

    assertThat(first).hasSize(64).matches("[0-9a-f]+").isEqualTo(second);
    String other =
        DatabaseKeyStore.forPlatform(DataDirectory.ensureCreated(temp.resolve("other")))
            .loadOrCreate()
            .hex();
    assertThat(other).isNotEqualTo(first);
  }

  @Test
  void theKeyFileNamesItsProtector() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    DatabaseKeyStore.forPlatform(data).loadOrCreate();

    String content =
        Files.readString(data.root().resolve("keys").resolve(DatabaseKeyStore.FILE_NAME));
    String expected =
        OperatingSystem.current() == OperatingSystem.WINDOWS ? "protector=dpapi" : "protector=file";
    assertThat(content).startsWith(DatabaseKeyStore.HEADER + "\n").contains(expected);
  }

  @Test
  void onWindowsTheKeyIsNeverStoredInTheClear() throws Exception {
    assumeTrue(OperatingSystem.current() == OperatingSystem.WINDOWS);
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    String key = DatabaseKeyStore.forPlatform(data).loadOrCreate().hex();

    byte[] file =
        Files.readAllBytes(data.root().resolve("keys").resolve(DatabaseKeyStore.FILE_NAME));
    String decoded = new String(file, StandardCharsets.ISO_8859_1);
    assertThat(decoded).doesNotContain(key);
    byte[] raw = java.util.HexFormat.of().parseHex(key);
    String base64 = java.util.Base64.getEncoder().encodeToString(raw);
    assertThat(decoded).doesNotContain(base64);
  }

  @Test
  void onPosixTheKeyFileIsReadableOnlyByItsOwner() throws Exception {
    assumeTrue(OperatingSystem.current() != OperatingSystem.WINDOWS);
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    DatabaseKeyStore.forPlatform(data).loadOrCreate();

    Path keys = data.root().resolve("keys");
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(keys)))
        .isEqualTo("rwx------");
    assertThat(
            PosixFilePermissions.toString(
                Files.getPosixFilePermissions(keys.resolve(DatabaseKeyStore.FILE_NAME))))
        .isEqualTo("rw-------");
  }

  @Test
  void aDamagedKeyFileIsRefusedAndNeverReplaced() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    Path keyFile =
        Files.createDirectories(data.root().resolve("keys")).resolve(DatabaseKeyStore.FILE_NAME);
    Files.writeString(keyFile, "something else\n");

    assertThatThrownBy(() -> DatabaseKeyStore.forPlatform(data).loadOrCreate())
        .isInstanceOf(DatabaseKeyException.class);
    assertThat(Files.readString(keyFile)).isEqualTo("something else\n");
  }

  @Test
  void aKeyFromAnotherProtectorIsRefused() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    Path keyFile =
        Files.createDirectories(data.root().resolve("keys")).resolve(DatabaseKeyStore.FILE_NAME);
    Files.writeString(keyFile, DatabaseKeyStore.HEADER + "\nprotector=unknown\nAAAA\n");

    assertThatThrownBy(() -> DatabaseKeyStore.forPlatform(data).loadOrCreate())
        .isInstanceOf(DatabaseKeyException.class)
        .hasMessageContaining("unknown");
  }

  @Test
  void creatingAKeyWhereOneAppearedKeepsTheOneThatIsThere() throws Exception {
    DataDirectory data = DataDirectory.ensureCreated(temp.resolve("data"));
    DatabaseKeyStore store = DatabaseKeyStore.forPlatform(data);
    String first = store.loadOrCreate().hex();
    Path keyFile = data.keysDirectory().resolve(DatabaseKeyStore.FILE_NAME);
    byte[] before = Files.readAllBytes(keyFile);

    // As when another start stored its key between the check and the creation.
    String second = store.create(keyFile).hex();

    assertThat(second).isEqualTo(first);
    assertThat(Files.readAllBytes(keyFile)).isEqualTo(before);
    assertThat(data.keysDirectory().resolve(DatabaseKeyStore.FILE_NAME + ".partial"))
        .doesNotExist();
  }
}
