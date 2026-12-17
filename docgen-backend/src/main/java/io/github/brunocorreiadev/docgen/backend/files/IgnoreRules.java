package io.github.brunocorreiadev.docgen.backend.files;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import org.eclipse.jgit.ignore.IgnoreNode;

/**
 * {@code .gitignore} files of a repository, plus the project's own rules (D-14, EP05-T02).
 *
 * <p>Only JGit's rule matcher is used: no repository is opened. A {@code .gitignore} applies to its
 * directory and below; a deeper file wins over a shallower one, and within a file the last matching
 * rule wins, as in Git. The project's rules use the same syntax and are matched from the root,
 * after the {@code .gitignore} files. {@code .git/info/exclude} and global Git settings are not
 * read: the result must not depend on the machine.
 */
final class IgnoreRules {

  /** Largest {@code .gitignore} read; a larger one is ignored as a whole. */
  static final int MAX_IGNORE_FILE_BYTES = 256 * 1024;

  private record Level(String directory, IgnoreNode node) {}

  private final boolean respectGitignore;
  private final IgnoreNode projectRules;
  private final Deque<Level> levels = new ArrayDeque<>();

  IgnoreRules(boolean respectGitignore, String projectPatterns) {
    this.respectGitignore = respectGitignore;
    this.projectRules = parse(projectPatterns == null ? "" : projectPatterns);
  }

  /** Called when the walk enters {@code directory} (relative path, empty for the root). */
  void enter(String directory, Path absoluteDirectory) {
    IgnoreNode node = null;
    if (respectGitignore) {
      Path file = absoluteDirectory.resolve(".gitignore");
      // Read without following a link, and no more than the limit: the size is taken from what is
      // read, not asked first, so a file swapped in between cannot change it.
      if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
          byte[] bytes = in.readNBytes(MAX_IGNORE_FILE_BYTES + 1);
          if (bytes.length <= MAX_IGNORE_FILE_BYTES) {
            node = parse(new String(bytes, StandardCharsets.UTF_8));
          }
        } catch (IOException | UncheckedIOException e) {
          node = null;
        }
      }
    }
    levels.push(new Level(directory, node));
  }

  /** Called when the walk leaves the directory it last entered. */
  void leave() {
    levels.pop();
  }

  /** Whether {@code path} is excluded, and by what; {@code null} when it is not. */
  ExclusionReason check(String path, boolean directory) {
    for (Level level : levels) {
      if (level.node() == null) {
        continue;
      }
      String relative =
          level.directory().isEmpty() ? path : path.substring(level.directory().length() + 1);
      Boolean ignored = level.node().checkIgnored(relative, directory);
      if (ignored != null) {
        if (ignored) {
          return ExclusionReason.GITIGNORE;
        }
        break;
      }
    }
    Boolean byProject = projectRules.checkIgnored(path, directory);
    return Boolean.TRUE.equals(byProject) ? ExclusionReason.PROJECT_RULE : null;
  }

  private static IgnoreNode parse(String text) {
    IgnoreNode node = new IgnoreNode();
    try (InputStream in = new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))) {
      node.parse(in);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return node;
  }
}
