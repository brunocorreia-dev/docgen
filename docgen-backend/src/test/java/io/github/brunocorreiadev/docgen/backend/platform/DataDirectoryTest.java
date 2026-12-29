package io.github.brunocorreiadev.docgen.backend.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class DataDirectoryTest {

  @TempDir Path temp;

  @Test
  void createsMissingDirectoryAndExposesWellKnownPaths() throws IOException {
    Path root = temp.resolve("a/b/docgen");

    DataDirectory dataDirectory = DataDirectory.ensureCreated(root);

    assertThat(root).isDirectory();
    assertThat(dataDirectory.root()).isEqualTo(root);
    assertThat(dataDirectory.logFile()).isEqualTo(root.resolve("logs/docgen.log"));
    assertThat(dataDirectory.lockFile()).isEqualTo(root.resolve("docgen.lock"));
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void newDirectoryIsReadableOnlyByOwner() throws IOException {
    Path root = temp.resolve("private");

    DataDirectory.ensureCreated(root);

    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(root)))
        .isEqualTo("rwx------");
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void existingDirectoryOpenToOthersIsRestrictedToOwner() throws IOException {
    Path root = Files.createDirectory(temp.resolve("existing"));
    Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxr-xr-x"));

    DataDirectory.ensureCreated(root);

    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(root)))
        .isEqualTo("rwx------");
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void rejectsDirectoryOwnedByAnotherUser() throws IOException {
    assumeTrue("root".equals(System.getProperty("user.name")), "changing owners needs root");
    Path root = Files.createDirectory(temp.resolve("foreign"));
    UserPrincipal nobody =
        root.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName("nobody");
    Files.setOwner(root, nobody);

    assertThatThrownBy(() -> DataDirectory.ensureCreated(root))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("belongs to");
  }

  @Test
  void isSetUpOnlyWithADatabaseAndLookingCreatesNothing() throws IOException {
    Path missing = temp.resolve("missing");
    Path empty = Files.createDirectory(temp.resolve("empty"));
    Path used = temp.resolve("used");
    Files.createDirectories(DataDirectory.ensureCreated(used).databaseDirectory());

    assertThat(DataDirectory.isSetUp(missing)).isFalse();
    assertThat(DataDirectory.isSetUp(empty)).isFalse();
    assertThat(DataDirectory.isSetUp(used)).isTrue();
    assertThat(missing).doesNotExist();
    assertThat(empty).isEmptyDirectory();
  }

  @Test
  void rejectsRegularFile() throws IOException {
    Path file = Files.createFile(temp.resolve("not-a-dir"));

    assertThatThrownBy(() -> DataDirectory.ensureCreated(file))
        .isInstanceOf(FileAlreadyExistsException.class);
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void rejectsSymbolicLink() throws IOException {
    Path target = Files.createDirectory(temp.resolve("target"));
    Path link = Files.createSymbolicLink(temp.resolve("link"), target);

    assertThatThrownBy(() -> DataDirectory.ensureCreated(link))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("symbolic link");
  }
}
