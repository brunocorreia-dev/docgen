package io.github.brunocorreiadev.docgen.backend.files;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException.Problem;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Decides whether a directory may become a project's repository root (EP02-T05, threat T-08, risk
 * R-12). The first rule of the file guardian: every later read or write is confined to this root.
 *
 * <p>The path must be absolute, without {@code ..} segments, an existing readable directory. It is
 * stored as its real path (symbolic links resolved), so a link redirected later cannot move the
 * root, and the checks below apply to where the path really leads. Refused as roots: a filesystem
 * root, the user's home directory, system directories, credential directories in the home
 * directory, and anything that contains or is inside the DocGen data directory (database, logs).
 */
public final class RepositoryPathPolicy {

  private final Path dataDirectory;
  private final Path home;
  private final List<Path> sensitiveTrees;

  RepositoryPathPolicy(Path dataDirectory, Path home, List<Path> sensitiveTrees) {
    this.dataDirectory = realOrNormalized(Objects.requireNonNull(dataDirectory, "dataDirectory"));
    this.home = realOrNormalized(Objects.requireNonNull(home, "home"));
    this.sensitiveTrees =
        sensitiveTrees.stream().map(RepositoryPathPolicy::realOrNormalized).toList();
  }

  /** The policy for this machine. */
  public static RepositoryPathPolicy forCurrentSystem(DataDirectory dataDirectory) {
    Path home = Path.of(System.getProperty("user.home"));
    return new RepositoryPathPolicy(
        dataDirectory.root(), home, sensitiveTrees(OperatingSystem.current(), home));
  }

  /**
   * Checks {@code input} and returns the real path to store.
   *
   * @throws RepositoryPathException with the {@link Problem} when the path is refused
   */
  public Path validate(String input) {
    ThreadGuard.requireNotUiThread("validate repository path");
    if (input == null || input.isBlank()) {
      throw new RepositoryPathException(Problem.EMPTY, String.valueOf(input));
    }
    Path path;
    try {
      path = Path.of(input);
    } catch (InvalidPathException e) {
      throw new RepositoryPathException(Problem.INVALID, input, e);
    }
    if (!path.isAbsolute()) {
      throw new RepositoryPathException(Problem.RELATIVE, input);
    }
    for (Path element : path) {
      if (element.toString().equals("..")) {
        throw new RepositoryPathException(Problem.PARENT_SEGMENT, input);
      }
    }

    Path real;
    try {
      real = path.toRealPath();
    } catch (NoSuchFileException e) {
      throw new RepositoryPathException(Problem.NOT_FOUND, input, e);
    } catch (AccessDeniedException e) {
      throw new RepositoryPathException(Problem.NOT_READABLE, input, e);
    } catch (IOException e) {
      throw new RepositoryPathException(Problem.NOT_READABLE, input, e);
    }
    if (!Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)) {
      throw new RepositoryPathException(Problem.NOT_A_DIRECTORY, input);
    }
    requireListable(real, input);

    if (real.getParent() == null || real.equals(home) || isInSensitiveTree(real)) {
      throw new RepositoryPathException(Problem.SENSITIVE_LOCATION, input);
    }
    if (dataDirectory.startsWith(real) || real.startsWith(dataDirectory)) {
      throw new RepositoryPathException(Problem.OVERLAPS_DATA_DIRECTORY, input);
    }
    return real;
  }

  private boolean isInSensitiveTree(Path real) {
    return sensitiveTrees.stream().anyMatch(real::startsWith);
  }

  private static void requireListable(Path directory, String input) {
    if (!Files.isReadable(directory)) {
      throw new RepositoryPathException(Problem.NOT_READABLE, input);
    }
    try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
      entries.iterator().hasNext();
    } catch (IOException | SecurityException e) {
      throw new RepositoryPathException(Problem.NOT_READABLE, input, e);
    }
  }

  /** System and credential directories that are never a project root, nor contain one. */
  static List<Path> sensitiveTrees(OperatingSystem os, Path home) {
    List<Path> trees = new ArrayList<>();
    Stream.of(".ssh", ".gnupg", ".aws", ".azure", ".kube", ".docker", ".password-store")
        .map(home::resolve)
        .forEach(trees::add);
    switch (os) {
      case WINDOWS -> {
        Stream.of("SystemRoot", "ProgramFiles", "ProgramFiles(x86)", "ProgramData")
            .map(System::getenv)
            .filter(Objects::nonNull)
            .map(Path::of)
            .forEach(trees::add);
      }
      case MACOS -> {
        Stream.of(
                "/System",
                "/Library",
                "/bin",
                "/sbin",
                "/usr/bin",
                "/usr/sbin",
                "/usr/lib",
                "/private/etc",
                "/private/var/db",
                "/dev")
            .map(Path::of)
            .forEach(trees::add);
        trees.add(home.resolve("Library").resolve("Keychains"));
      }
      case LINUX -> {
        Stream.of(
                "/etc",
                "/proc",
                "/sys",
                "/dev",
                "/boot",
                "/bin",
                "/sbin",
                "/lib",
                "/lib32",
                "/lib64",
                "/usr/bin",
                "/usr/sbin",
                "/usr/lib",
                "/usr/libexec",
                "/run")
            .map(Path::of)
            .forEach(trees::add);
      }
    }
    return List.copyOf(trees);
  }

  private static Path realOrNormalized(Path path) {
    Path absolute = path.toAbsolutePath().normalize();
    try {
      return absolute.toRealPath();
    } catch (IOException e) {
      return absolute;
    }
  }
}
