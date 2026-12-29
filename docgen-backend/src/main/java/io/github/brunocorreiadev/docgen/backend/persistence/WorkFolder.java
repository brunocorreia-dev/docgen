package io.github.brunocorreiadev.docgen.backend.persistence;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A folder for the work on a copy of the database, private to the user and gone when it is closed.
 *
 * <p>What is in it is as encrypted as the database itself, so one that a killed process left behind
 * tells nobody anything. It only takes room, until the next work in the same place removes it.
 */
final class WorkFolder implements AutoCloseable {

  static final String PREFIX = ".docgen-backup-work-";

  /** Longer than any work on a copy takes, so that nobody still uses the folder. */
  private static final Duration ABANDONED = Duration.ofDays(1);

  private static final Logger log = LoggerFactory.getLogger(WorkFolder.class);

  private final Path path;

  private WorkFolder(Path path) {
    this.path = path;
  }

  static WorkFolder in(Path parent) throws IOException {
    deleteLeftovers(parent);
    return new WorkFolder(Files.createTempDirectory(parent, PREFIX));
  }

  Path path() {
    return path;
  }

  private static void deleteLeftovers(Path parent) throws IOException {
    List<Path> folders;
    try (Stream<Path> found = Files.list(parent)) {
      folders =
          found
              .filter(path -> path.getFileName().toString().startsWith(PREFIX))
              .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
              .toList();
    }
    for (Path folder : folders) {
      try {
        Instant used = Files.getLastModifiedTime(folder).toInstant();
        if (used.plus(ABANDONED).isBefore(Instant.now())) {
          delete(folder);
        }
      } catch (IOException e) {
        // Another process may be removing it too.
        log.warn("Could not remove the abandoned work folder {}", folder, e);
      }
    }
  }

  @Override
  public void close() {
    try {
      delete(path);
    } catch (IOException e) {
      // The work itself is done, or failed for a reason that matters more than this one.
      log.warn("Could not remove the work folder {}", path, e);
    }
  }

  /** Links are removed and never followed. */
  private static void delete(Path folder) throws IOException {
    if (!Files.exists(folder)) {
      return; // Moved away: the work is the result.
    }
    Files.walkFileTree(
        folder,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
              throws IOException {
            Files.delete(file);
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult postVisitDirectory(Path directory, IOException failure)
              throws IOException {
            if (failure != null) {
              throw failure;
            }
            Files.delete(directory);
            return FileVisitResult.CONTINUE;
          }
        });
  }
}
