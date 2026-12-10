package io.github.brunocorreiadev.docgen.backend.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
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
  void existingDirectoryKeepsItsPermissions() throws IOException {
    Path root = Files.createDirectory(temp.resolve("existing"));
    Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxr-x---"));

    DataDirectory.ensureCreated(root);

    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(root)))
        .isEqualTo("rwxr-x---");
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
