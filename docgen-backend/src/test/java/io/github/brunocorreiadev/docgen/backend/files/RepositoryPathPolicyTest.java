package io.github.brunocorreiadev.docgen.backend.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException.Problem;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class RepositoryPathPolicyTest {

  @TempDir Path temp;

  private Path dataDirectory;
  private Path home;
  private Path sensitive;
  private Path repository;
  private RepositoryPathPolicy policy;

  @BeforeEach
  void setUp() throws IOException {
    dataDirectory = Files.createDirectories(temp.resolve("home/.local/share/docgen"));
    home = temp.resolve("home");
    sensitive = Files.createDirectories(temp.resolve("system/etc"));
    repository = Files.createDirectories(temp.resolve("work/my-repo"));
    policy = new RepositoryPathPolicy(dataDirectory, home, List.of(sensitive));
  }

  @Test
  void acceptsAReadableDirectoryAndReturnsItsRealPath() throws IOException {
    assertThat(policy.validate(repository.toString())).isEqualTo(repository.toRealPath());
  }

  @Test
  void refusesEmptyRelativeAndParentSegments() {
    assertProblem(null, Problem.EMPTY);
    assertProblem("  ", Problem.EMPTY);
    assertProblem("work/my-repo", Problem.RELATIVE);
    assertProblem(repository.resolve("..").resolve("my-repo").toString(), Problem.PARENT_SEGMENT);
  }

  @Test
  void refusesMissingPathsAndFiles() throws IOException {
    assertProblem(temp.resolve("nowhere").toString(), Problem.NOT_FOUND);
    Path file = Files.writeString(temp.resolve("file.txt"), "x");
    assertProblem(file.toString(), Problem.NOT_A_DIRECTORY);
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void refusesADirectoryTheUserCannotRead() throws IOException {
    assumeFalse("root".equals(System.getProperty("user.name")), "root reads everything");
    Path locked = Files.createDirectories(temp.resolve("work/locked"));
    Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("-wx------"));
    try {
      assertProblem(locked.toString(), Problem.NOT_READABLE);
    } finally {
      Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
    }
  }

  @Test
  void followsASymbolicLinkAndStoresWhereItLeads() throws IOException {
    Path link = symbolicLink(temp.resolve("link-to-repo"), repository);

    assertThat(policy.validate(link.toString())).isEqualTo(repository.toRealPath());
  }

  @Test
  void refusesASymbolicLinkIntoASensitiveDirectory() throws IOException {
    Path link = symbolicLink(temp.resolve("innocent-name"), sensitive);

    assertProblem(link.toString(), Problem.SENSITIVE_LOCATION);
  }

  @Test
  void refusesSensitiveLocations() throws IOException {
    assertProblem(sensitive.toString(), Problem.SENSITIVE_LOCATION);
    assertProblem(
        Files.createDirectories(sensitive.resolve("sub")).toString(), Problem.SENSITIVE_LOCATION);
    assertProblem(home.toString(), Problem.SENSITIVE_LOCATION);
    assertProblem(temp.getRoot().toString(), Problem.SENSITIVE_LOCATION);
  }

  @Test
  void refusesAnyOverlapWithTheDataDirectory() throws IOException {
    assertProblem(home.resolve(".local").toString(), Problem.OVERLAPS_DATA_DIRECTORY);
    assertProblem(dataDirectory.toString(), Problem.OVERLAPS_DATA_DIRECTORY);
    Path inside = Files.createDirectories(dataDirectory.resolve("database"));
    assertProblem(inside.toString(), Problem.OVERLAPS_DATA_DIRECTORY);
  }

  @Test
  void systemListCoversCredentialAndSystemDirectories() {
    Path userHome = Path.of("/home/user");
    assertThat(RepositoryPathPolicy.sensitiveTrees(OperatingSystem.LINUX, userHome))
        .contains(Path.of("/etc"), Path.of("/proc"), userHome.resolve(".ssh"));
    assertThat(RepositoryPathPolicy.sensitiveTrees(OperatingSystem.MACOS, userHome))
        .contains(Path.of("/System"), userHome.resolve("Library/Keychains"));
  }

  private void assertProblem(String input, Problem expected) {
    assertThatThrownBy(() -> policy.validate(input))
        .isInstanceOf(RepositoryPathException.class)
        .extracting(e -> ((RepositoryPathException) e).problem())
        .isEqualTo(expected);
  }

  private static Path symbolicLink(Path link, Path target) throws IOException {
    try {
      return Files.createSymbolicLink(link, target);
    } catch (UnsupportedOperationException | FileSystemException e) {
      assumeTrue(false, "symbolic links not available: " + e.getMessage());
      throw e;
    }
  }
}
