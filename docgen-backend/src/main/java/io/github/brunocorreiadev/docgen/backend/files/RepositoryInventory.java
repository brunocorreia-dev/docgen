package io.github.brunocorreiadev.docgen.backend.files;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Walks a repository without following symbolic links (EP05-T01).
 *
 * <p>Every entry is checked in this order: symbolic link, special file, default directory,
 * sensitive file, {@code .gitignore} and project rules, depth and entry limits. Excluded
 * directories are not entered. Nothing is read here except {@code .gitignore} files.
 */
final class RepositoryInventory {

  /** Directories never read: version control data, dependencies and build output. */
  static final Set<String> DEFAULT_DIRECTORIES =
      Set.of(
          ".git",
          ".hg",
          ".svn",
          "node_modules",
          ".venv",
          "venv",
          "__pycache__",
          ".mypy_cache",
          ".pytest_cache",
          ".ruff_cache",
          ".tox",
          ".gradle",
          ".idea",
          ".vscode",
          "target",
          "build",
          "dist",
          "out",
          ".next",
          ".nuxt",
          ".cache",
          "coverage");

  /**
   * Version control data: refused as a file name too, since a worktree's {@code .git} is a file.
   */
  private static final Set<String> VERSION_CONTROL = Set.of(".git", ".hg", ".svn");

  /** The short name Windows gives to {@code .git}, which opens the same folder. */
  private static final Pattern GIT_SHORT_NAME = Pattern.compile("(?i)git~[0-9]+");

  private RepositoryInventory() {}

  /**
   * Why the file at {@code path} is out of DocGen's reach, whether it exists or not: the same rules
   * as the walk, applied to one path. Names are compared without case, because {@code .GIT} is
   * {@code .git} on macOS and Windows.
   *
   * @return null when nothing excludes it
   */
  static ExclusionReason exclusionOf(Path root, FileLimits limits, IgnoreRules rules, String path) {
    String[] segments = path.split("/");
    if (segments.length > limits.maxDepth()) {
      return ExclusionReason.DEPTH_LIMIT;
    }
    rules.enter("", root);
    Path directory = root;
    String relative = "";
    for (int i = 0; i < segments.length; i++) {
      boolean last = i == segments.length - 1;
      String name = segments[i].toLowerCase(Locale.ROOT);
      relative = relative.isEmpty() ? segments[i] : relative + "/" + segments[i];
      if (VERSION_CONTROL.contains(name)
          || GIT_SHORT_NAME.matcher(name).matches()
          || (!last && DEFAULT_DIRECTORIES.contains(name))) {
        return ExclusionReason.DEFAULT_DIRECTORY;
      }
      if (last ? SensitiveFiles.isSensitive(path) : SensitiveFiles.isSensitiveDirectory(name)) {
        return ExclusionReason.SENSITIVE_FILE;
      }
      ExclusionReason ignored = rules.check(relative, !last);
      if (ignored != null) {
        return ignored;
      }
      if (!last) {
        directory = directory.resolve(segments[i]);
        rules.enter(relative, directory);
      }
    }
    return null;
  }

  static Inventory take(Path root, FileLimits limits, IgnoreRules rules) {
    Walker walker = new Walker(root, limits, rules);
    try {
      // No FOLLOW_LINKS: links are reported, never entered. Depth + 1 so that entries one level
      // too deep are still seen and reported instead of silently missing.
      Files.walkFileTree(
          root, EnumSet.noneOf(java.nio.file.FileVisitOption.class), limits.maxDepth() + 1, walker);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not walk the repository", e);
    }
    walker.files.sort(Comparator.comparing(InventoryEntry::path));
    walker.excluded.sort(Comparator.comparing(ExcludedEntry::path));
    return new Inventory(walker.files, walker.excluded, walker.truncated);
  }

  private static final class Walker implements FileVisitor<Path> {
    private final Path root;
    private final FileLimits limits;
    private final IgnoreRules rules;
    final List<InventoryEntry> files = new ArrayList<>();
    final List<ExcludedEntry> excluded = new ArrayList<>();
    boolean truncated;
    private int visited;

    Walker(Path root, FileLimits limits, IgnoreRules rules) {
      this.root = root;
      this.limits = limits;
      this.rules = rules;
    }

    private String relative(Path path) {
      return root.relativize(path).toString().replace('\\', '/');
    }

    private int depth(Path path) {
      return root.relativize(path).getNameCount();
    }

    private boolean overLimit() {
      if (++visited > limits.maxEntries()) {
        truncated = true;
        return true;
      }
      return false;
    }

    @Override
    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
      if (dir.equals(root)) {
        rules.enter("", dir);
        return FileVisitResult.CONTINUE;
      }
      if (overLimit()) {
        return FileVisitResult.TERMINATE;
      }
      String path = relative(dir);
      String name = dir.getFileName().toString();
      ExclusionReason reason = null;
      if (DEFAULT_DIRECTORIES.contains(name)) {
        reason = ExclusionReason.DEFAULT_DIRECTORY;
      } else if (SensitiveFiles.isSensitiveDirectory(name)) {
        reason = ExclusionReason.SENSITIVE_FILE;
      } else if (depth(dir) > limits.maxDepth()) {
        reason = ExclusionReason.DEPTH_LIMIT;
      } else {
        reason = rules.check(path, true);
      }
      if (reason != null) {
        excluded.add(new ExcludedEntry(path + "/", reason));
        return FileVisitResult.SKIP_SUBTREE;
      }
      rules.enter(path, dir);
      return FileVisitResult.CONTINUE;
    }

    @Override
    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
      if (overLimit()) {
        return FileVisitResult.TERMINATE;
      }
      String path = relative(file);
      ExclusionReason reason;
      if (attrs.isSymbolicLink()) {
        reason = ExclusionReason.SYMBOLIC_LINK;
      } else if (attrs.isDirectory()) {
        // Only reached for directories beyond the walk depth.
        excluded.add(new ExcludedEntry(path + "/", ExclusionReason.DEPTH_LIMIT));
        return FileVisitResult.CONTINUE;
      } else if (!attrs.isRegularFile()) {
        reason = ExclusionReason.SPECIAL_FILE;
      } else if (depth(file) > limits.maxDepth()) {
        reason = ExclusionReason.DEPTH_LIMIT;
      } else if (SensitiveFiles.isSensitive(path)) {
        reason = ExclusionReason.SENSITIVE_FILE;
      } else {
        reason = rules.check(path, false);
      }
      if (reason != null) {
        excluded.add(new ExcludedEntry(path, reason));
      } else {
        files.add(
            new InventoryEntry(
                path, attrs.size(), attrs.lastModifiedTime().to(TimeUnit.NANOSECONDS)));
      }
      return FileVisitResult.CONTINUE;
    }

    @Override
    public FileVisitResult visitFileFailed(Path file, IOException exc) {
      if (!file.equals(root)) {
        excluded.add(new ExcludedEntry(relative(file), ExclusionReason.UNREADABLE));
      }
      return FileVisitResult.CONTINUE;
    }

    @Override
    public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
      if (exc != null && !dir.equals(root)) {
        excluded.add(new ExcludedEntry(relative(dir) + "/", ExclusionReason.UNREADABLE));
      }
      rules.leave();
      return FileVisitResult.CONTINUE;
    }
  }
}
