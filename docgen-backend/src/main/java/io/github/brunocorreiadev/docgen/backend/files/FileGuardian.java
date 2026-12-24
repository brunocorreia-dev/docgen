package io.github.brunocorreiadev.docgen.backend.files;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.engine.RequestSize;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.IncludedFile;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.PackagedFile;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.Report;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The only component that reads the user's repository (D-05, EP-05).
 *
 * <p>The inventory walks the repository without following links and applies the exclusion rules. A
 * context package then reads the allowed files in priority order (documentation and manifests
 * first, then by depth), skipping binaries and files over the size limit, replacing secrets, and
 * stopping at the package limits. Files are opened without following links, so a file replaced by a
 * link after the inventory is not read.
 */
@Service
public class FileGuardian {

  private static final Set<String> MANIFESTS =
      Set.of(
          "pom.xml",
          "package.json",
          "pyproject.toml",
          "build.gradle",
          "build.gradle.kts",
          "settings.gradle",
          "settings.gradle.kts",
          "go.mod",
          "cargo.toml",
          "requirements.txt",
          "dockerfile",
          "docker-compose.yml",
          "compose.yaml");

  /** A larger file is told by its size and its time, so that a data set is not read again. */
  private static final long MAX_HASHED_BYTES = 8L * 1024 * 1024;

  private final SettingsService settings;
  private final FileLimits limits;

  @Autowired
  FileGuardian(SettingsService settings) {
    this(settings, FileLimits.DEFAULT);
  }

  FileGuardian(SettingsService settings, FileLimits limits) {
    this.settings = settings;
    this.limits = limits;
  }

  public FileLimits limits() {
    return limits;
  }

  /** Files and exclusions of the project's repository, sorted by path. */
  public Inventory inventory(ProjectInfo project) {
    ThreadGuard.requireNotUiThread("repository inventory");
    return RepositoryInventory.take(project.repositoryPath(), limits, rules(project));
  }

  /**
   * Why an agent may not touch the file at {@code path}, whether it exists or not (T-43): what the
   * inventory would leave out, an agent may not create, change or delete either. Empty when nothing
   * is in the way.
   *
   * @param path a safe relative path ({@link AuthorizedWriter#isValidRelativePath}), with '/'
   */
  public Optional<ExclusionReason> exclusionOf(ProjectInfo project, String path) {
    ThreadGuard.requireNotUiThread("repository rules");
    return Optional.ofNullable(
        RepositoryInventory.exclusionOf(project.repositoryPath(), limits, rules(project), path));
  }

  /**
   * What the allowed files hold now. Read whole, binary ones too, because any of them may decide
   * whether a test passes.
   *
   * @return empty when it cannot be told: the inventory stopped at a limit, or a file could not be
   *     read. Whoever compares must then take the files for changed
   */
  public Optional<ContentSnapshot> snapshot(ProjectInfo project) {
    try {
      Inventory inventory = inventory(project);
      Path root = project.repositoryPath();
      Path realRoot = realPath(root);
      if (inventory.truncated() || realRoot == null) {
        return Optional.empty();
      }
      Map<String, String> marks = new HashMap<>();
      for (InventoryEntry entry : inventory.files()) {
        Path file = root.resolve(entry.path());
        // The folders above a file are followed by the system: see read().
        if (!insideRoot(file, realRoot)) {
          return Optional.empty();
        }
        marks.put(
            entry.path(),
            entry.size() > MAX_HASHED_BYTES
                ? entry.size() + " " + entry.modifiedNanos()
                : AuthorizedWriter.hashOf(file));
      }
      return Optional.of(new ContentSnapshot(marks));
    } catch (UncheckedIOException e) {
      return Optional.empty();
    }
  }

  private IgnoreRules rules(ProjectInfo project) {
    boolean respectGitignore =
        Boolean.parseBoolean(settings.get(project.id(), Settings.FILES_RESPECT_GITIGNORE));
    return new IgnoreRules(
        respectGitignore, settings.get(project.id(), Settings.FILES_EXCLUDE_PATTERNS));
  }

  /** Reads the project's allowed files into a package for the engine. */
  public ContextPackage contextPackage(ProjectInfo project) {
    return contextPackage(project, inventory(project));
  }

  /**
   * Reads single files of an inventory, with the same checks, limits and redaction as a context
   * package. Only paths of that inventory are read: an ignored or sensitive file stays out even
   * when a caller names it (D-46).
   */
  public Reader reader(ProjectInfo project, Inventory inventory) {
    ThreadGuard.requireNotUiThread("repository reader");
    return new Reader(project.repositoryPath(), inventory);
  }

  /** See {@link #reader}. */
  public final class Reader {
    private final Path root;
    private final Path realRoot;
    private final Set<String> allowed;

    private Reader(Path root, Inventory inventory) {
      this.root = root;
      this.realRoot = realPath(root);
      this.allowed =
          inventory.files().stream()
              .map(InventoryEntry::path)
              .collect(Collectors.toUnmodifiableSet());
    }

    /** The file with its secrets replaced; empty when it is not text, too large or refused. */
    public Optional<PackagedFile> read(String path) {
      if (!allowed.contains(path)) {
        return Optional.empty();
      }
      Read read = FileGuardian.this.read(root, realRoot, path);
      if (read.reason() != null) {
        return Optional.empty();
      }
      SecretRedactor.Redaction redaction = SecretRedactor.redact(read.text());
      return Optional.of(new PackagedFile(path, redaction.text(), redaction.count()));
    }
  }

  ContextPackage contextPackage(ProjectInfo project, Inventory inventory) {
    ThreadGuard.requireNotUiThread("context package");
    Path root = project.repositoryPath();
    List<PackagedFile> files = new ArrayList<>();
    List<IncludedFile> included = new ArrayList<>();
    List<ExcludedEntry> excluded = new ArrayList<>(inventory.excluded());
    long bytes = 0;
    long cost = 0;
    boolean truncated = inventory.truncated();

    List<InventoryEntry> ordered = new ArrayList<>(inventory.files());
    ordered.sort(
        Comparator.comparingInt(FileGuardian::priority).thenComparing(InventoryEntry::path));
    Path realRoot = realPath(root);
    for (InventoryEntry entry : ordered) {
      if (entry.size() > limits.maxFileBytes()) {
        excluded.add(new ExcludedEntry(entry.path(), ExclusionReason.TOO_LARGE));
        continue;
      }
      if (files.size() >= limits.maxPackageFiles()) {
        excluded.add(new ExcludedEntry(entry.path(), ExclusionReason.FILE_COUNT_LIMIT));
        truncated = true;
        continue;
      }
      Read read = read(root, realRoot, entry.path());
      if (read.reason() != null) {
        excluded.add(new ExcludedEntry(entry.path(), read.reason()));
        continue;
      }
      SecretRedactor.Redaction redaction = SecretRedactor.redact(read.text());
      long fileCost = RequestSize.file(entry.path(), redaction.text());
      if (cost + fileCost > limits.maxPackageCost()) {
        excluded.add(new ExcludedEntry(entry.path(), ExclusionReason.TOTAL_SIZE_LIMIT));
        truncated = true;
        continue;
      }
      cost += fileCost;
      bytes += read.bytes();
      files.add(new PackagedFile(entry.path(), redaction.text(), redaction.count()));
      included.add(new IncludedFile(entry.path(), read.bytes(), redaction.count()));
    }
    excluded.sort(Comparator.comparing(ExcludedEntry::path));
    return new ContextPackage(files, new Report(included, excluded, bytes, truncated));
  }

  private record Read(String text, long bytes, ExclusionReason reason) {}

  /**
   * Reads one file of the inventory. Opening it does not follow a link, but the folders above it
   * are followed by the system: so their real place is checked before the file is opened and again
   * once it has been read, in case one of them was replaced by a link since the inventory.
   */
  private Read read(Path root, Path realRoot, String relative) {
    Path file = root.resolve(relative);
    if (realRoot == null || !insideRoot(file, realRoot)) {
      return new Read(null, 0, ExclusionReason.SYMBOLIC_LINK);
    }
    byte[] data;
    try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
      data = in.readNBytes(limits.maxFileBytes() + 1);
    } catch (IOException | SecurityException e) {
      return new Read(null, 0, ExclusionReason.UNREADABLE);
    }
    if (!insideRoot(file, realRoot)) {
      return new Read(null, 0, ExclusionReason.SYMBOLIC_LINK);
    }
    if (data.length > limits.maxFileBytes()) {
      return new Read(null, 0, ExclusionReason.TOO_LARGE);
    }
    for (byte b : data) {
      if (b == 0) {
        return new Read(null, 0, ExclusionReason.BINARY);
      }
    }
    try {
      String text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(data))
              .toString();
      if (text.startsWith("\uFEFF")) {
        text = text.substring(1);
      }
      return new Read(text, data.length, null);
    } catch (CharacterCodingException e) {
      return new Read(null, 0, ExclusionReason.BINARY);
    }
  }

  private static Path realPath(Path root) {
    try {
      return root.toRealPath();
    } catch (IOException | SecurityException e) {
      return null;
    }
  }

  /** Whether the folder that holds {@code file} really is inside the repository. */
  private static boolean insideRoot(Path file, Path realRoot) {
    try {
      return file.getParent().toRealPath().startsWith(realRoot);
    } catch (IOException | SecurityException e) {
      return false;
    }
  }

  /** Lower first: root documentation, manifests, other documentation, then shallower paths. */
  static int priority(InventoryEntry entry) {
    String path = entry.path();
    String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    int depth = (int) path.chars().filter(c -> c == '/').count();
    if (depth == 0 && name.startsWith("readme")) {
      return 0;
    }
    if (MANIFESTS.contains(name) || name.matches("requirements.*\\.txt")) {
      return 1 + depth;
    }
    if (name.endsWith(".md") || name.endsWith(".adoc") || name.endsWith(".rst")) {
      return 20 + depth;
    }
    return 40 + depth;
  }

  /** Bytes the text takes once written as a JSON string. */
  static long jsonCost(String text) {
    return RequestSize.json(text);
  }
}
