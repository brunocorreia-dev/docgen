package io.github.brunocorreiadev.docgen.backend.files;

import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException.Problem;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import io.github.brunocorreiadev.docgen.backend.tasks.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The only way DocGen writes into a user's directory (EP05-T07, threat T-10).
 *
 * <p>A write needs, all at once: the user's confirmation for this write; for a repository, the
 * project's write permission; a relative target without {@code ..} that stays under the allowed
 * root; no symbolic link on the way; the existing directory; and the hash the user reviewed (absent
 * when the file must not exist yet), so that a file changed in the meantime is never overwritten.
 * The previous content is copied to the data directory first, and the new content is written to a
 * temporary file in the same directory and moved over the target atomically.
 */
@Service
public class AuthorizedWriter {

  private static final Logger log = LoggerFactory.getLogger(AuthorizedWriter.class);
  private static final Pattern SEGMENT = Pattern.compile("[^\\x00-\\x1f<>:\"|?*\\\\]{1,255}");
  private static final Pattern WINDOWS_RESERVED =
      Pattern.compile(
          "(?i)(?:CON|PRN|AUX|NUL|COM[0-9\u00B9\u00B2\u00B3]|LPT[0-9\u00B9\u00B2\u00B3])(?:\\..*)?");
  private static final DateTimeFormatter STAMP =
      DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

  private final DataDirectory dataDirectory;
  private final Clock clock;
  private final List<Path> refusedExportTrees;

  @Autowired
  AuthorizedWriter(DataDirectory dataDirectory, Clock clock) {
    this(
        dataDirectory,
        clock,
        RepositoryPathPolicy.sensitiveTrees(
            OperatingSystem.current(), Path.of(System.getProperty("user.home"))));
  }

  /**
   * @param refusedExportTrees system and credential folders an export never goes into
   */
  AuthorizedWriter(DataDirectory dataDirectory, Clock clock, List<Path> refusedExportTrees) {
    this.dataDirectory = dataDirectory;
    this.clock = clock;
    this.refusedExportTrees =
        refusedExportTrees.stream().map(AuthorizedWriter::realOrNormalized).toList();
  }

  /**
   * @param path the file written
   * @param sha256 hash of the new content
   * @param backup copy of the previous content, if the file existed
   */
  public record WriteResult(Path path, String sha256, Optional<Path> backup) {}

  /** Largest existing file read as text to show a difference before a write. */
  public static final int MAX_PREVIEW_BYTES = 2 * 1024 * 1024;

  /**
   * A file a write would replace.
   *
   * @param text its content, when it is UTF-8 text no larger than {@value #MAX_PREVIEW_BYTES} bytes
   */
  public record ExistingFile(String sha256, Optional<String> text) {}

  /**
   * What is at {@code relativePath} now, read without following links, so the user can see the
   * difference before confirming; empty when nothing is there.
   */
  public Optional<ExistingFile> current(Path root, String relativePath) {
    ThreadGuard.requireNotUiThread("read file");
    Path target = resolve(root, relativePath);
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      return Optional.empty();
    }
    if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new WriteRefusedException(Problem.NOT_A_FILE, relativePath);
    }
    try (InputStream in = Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS)) {
      byte[] bytes = in.readNBytes(MAX_PREVIEW_BYTES + 1);
      if (bytes.length > MAX_PREVIEW_BYTES) {
        return Optional.of(new ExistingFile(hashOf(target), Optional.empty()));
      }
      Optional<String> text;
      try {
        text =
            Optional.of(
                StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString());
      } catch (CharacterCodingException e) {
        text = Optional.empty();
      }
      return Optional.of(new ExistingFile(sha256(bytes), text));
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + relativePath, e);
    }
  }

  /** SHA-256 of the file's current content, or empty when it does not exist. */
  public Optional<String> currentHash(Path root, String relativePath) {
    ThreadGuard.requireNotUiThread("hash file");
    Path target = resolve(root, relativePath);
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      return Optional.empty();
    }
    return Optional.of(hashOf(target));
  }

  /**
   * Writes {@code content} to {@code relativePath} inside the project's repository.
   *
   * @param expectedSha256 hash of the content the user reviewed, or {@code null} if the file must
   *     not exist yet
   * @param confirmed whether the user confirmed this write after seeing the difference
   */
  public WriteResult writeToRepository(
      ProjectInfo project,
      String relativePath,
      String content,
      String expectedSha256,
      boolean confirmed) {
    requireConfirmed(confirmed);
    if (!project.repositoryWriteAllowed()) {
      throw new WriteRefusedException(Problem.WRITE_NOT_ALLOWED, project.name());
    }
    return write(project.repositoryPath(), relativePath, content, expectedSha256, project.id());
  }

  /**
   * Exports {@code content} as {@code fileName} into a directory the user chose (EP07-T07).
   *
   * <p>A link in {@code directory} is followed, as the folder picker does (a documents folder kept
   * elsewhere is common), and the checks apply to the folder it really leads to: never the DocGen
   * data folder, nor a system or credential folder (the same list that is refused as a repository).
   *
   * @param directory absolute path of an existing directory
   */
  public WriteResult export(
      Path directory, String fileName, String content, String expectedSha256, boolean confirmed) {
    requireConfirmed(confirmed);
    if (!directory.isAbsolute()) {
      throw new WriteRefusedException(Problem.INVALID_EXPORT_DIRECTORY, "not absolute");
    }
    for (Path element : directory) {
      if (element.toString().equals("..")) {
        throw new WriteRefusedException(Problem.INVALID_EXPORT_DIRECTORY, "has ..");
      }
    }
    Path real;
    try {
      real = directory.toRealPath();
    } catch (IOException e) {
      throw new WriteRefusedException(Problem.INVALID_EXPORT_DIRECTORY, "does not exist");
    }
    if (!Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)) {
      throw new WriteRefusedException(Problem.INVALID_EXPORT_DIRECTORY, "not a directory");
    }
    Path data = realOrNormalized(dataDirectory.root());
    if (real.startsWith(data) || data.startsWith(real)) {
      throw new WriteRefusedException(Problem.INVALID_EXPORT_DIRECTORY, "overlaps the data folder");
    }
    if (real.getParent() == null || refusedExportTrees.stream().anyMatch(real::startsWith)) {
      throw new WriteRefusedException(Problem.INVALID_EXPORT_DIRECTORY, "system folder");
    }
    if (fileName.contains("/") || fileName.contains("\\")) {
      throw new WriteRefusedException(Problem.OUTSIDE_ROOT, "file name with a separator");
    }
    return write(real, fileName, content, expectedSha256, null);
  }

  /**
   * The real path, so that both sides of a comparison name folders the same way (macOS {@code /var}
   * is {@code /private/var}; Windows short names expand).
   */
  private static Path realOrNormalized(Path path) {
    Path absolute = path.toAbsolutePath().normalize();
    try {
      return absolute.toRealPath();
    } catch (IOException e) {
      return absolute;
    }
  }

  private static void requireConfirmed(boolean confirmed) {
    ThreadGuard.requireNotUiThread("write file");
    if (!confirmed) {
      throw new WriteRefusedException(Problem.NOT_CONFIRMED, "the user did not confirm");
    }
  }

  private WriteResult write(
      Path root, String relativePath, String content, String expectedSha256, UUID projectId) {
    Path target = resolve(root, relativePath);
    Path parent = target.getParent();
    if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
      throw new WriteRefusedException(Problem.NO_PARENT_DIRECTORY, relativePath);
    }
    boolean exists = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
    if (exists && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new WriteRefusedException(Problem.NOT_A_FILE, relativePath);
    }
    String current = exists ? hashOf(target) : null;
    if (expectedSha256 == null ? exists : !expectedSha256.equals(current)) {
      throw new WriteRefusedException(Problem.CONFLICT, relativePath);
    }

    Optional<Path> backup = exists ? Optional.of(backup(target, projectId)) : Optional.empty();
    byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
    Path temporary = null;
    try {
      temporary = Files.createTempFile(parent, ".docgen-", ".tmp");
      try (FileChannel channel =
          FileChannel.open(
              temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
        // One write may take only part of the buffer: write until all of it is on disk.
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
          channel.write(buffer);
        }
        channel.force(true);
      }
      // Last checks right before the move: no folder on the way has become a link, and the file
      // is still what the user reviewed.
      requireNoLink(root, target, relativePath);
      boolean stillExists = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
      String latest = stillExists ? hashOf(target) : null;
      if (expectedSha256 == null ? stillExists : !expectedSha256.equals(latest)) {
        throw new WriteRefusedException(Problem.CONFLICT, relativePath);
      }
      try {
        Files.move(
            temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
      }
      temporary = null;
    } catch (IOException e) {
      throw new UncheckedIOException("Could not write " + relativePath, e);
    } finally {
      if (temporary != null) {
        try {
          Files.deleteIfExists(temporary);
        } catch (IOException ignored) {
          // Nothing else to do; the temporary file is hidden and harmless.
        }
      }
    }
    log.info("wrote {} ({} bytes) after confirmation", relativePath, bytes.length);
    return new WriteResult(target, sha256(bytes), backup);
  }

  /**
   * A file or directory name every supported system accepts and shows as it is: no control or
   * invisible character, none of {@code <>:"|?*\\}, no dot or space at the end, and not a name
   * Windows reserves for devices.
   */
  static boolean validName(String segment) {
    if (!SEGMENT.matcher(segment).matches()
        || segment.endsWith(".")
        || segment.endsWith(" ")
        || WINDOWS_RESERVED.matcher(segment).matches()) {
      return false;
    }
    return segment
        .codePoints()
        .noneMatch(c -> {
          int type = Character.getType(c);
          return type == Character.CONTROL
              || type == Character.FORMAT
              || type == Character.LINE_SEPARATOR
              || type == Character.PARAGRAPH_SEPARATOR
              || type == Character.SURROGATE;
        });
  }

  /** The target inside {@code root}; refuses anything that could leave it or pass a link. */
  private static Path resolve(Path root, String relativePath) {
    if (relativePath == null || relativePath.isBlank()) {
      throw new WriteRefusedException(Problem.OUTSIDE_ROOT, "empty path");
    }
    String normalized = relativePath.replace('\\', '/');
    if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")) {
      throw new WriteRefusedException(Problem.OUTSIDE_ROOT, "absolute path");
    }
    for (String segment : normalized.split("/", -1)) {
      if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
        throw new WriteRefusedException(Problem.OUTSIDE_ROOT, "invalid segment");
      }
      if (!validName(segment)) {
        throw new WriteRefusedException(Problem.INVALID_NAME, "invalid name");
      }
    }
    Path target = root.resolve(normalized).normalize();
    if (!target.startsWith(root) || target.equals(root)) {
      throw new WriteRefusedException(Problem.OUTSIDE_ROOT, relativePath);
    }
    requireNoLink(root, target, relativePath);
    return target;
  }

  /**
   * Refuses a link anywhere between {@code root} and {@code target}, and a parent folder whose real
   * place is not inside the root (a link that a check of each element could miss, such as a Windows
   * junction). Run when the path is resolved and again right before the write lands: the system
   * follows links in folders even when the file itself is opened without following one.
   */
  private static void requireNoLink(Path root, Path target, String relativePath) {
    Path current = root;
    for (Path element : root.relativize(target)) {
      current = current.resolve(element);
      if (Files.isSymbolicLink(current)) {
        throw new WriteRefusedException(Problem.SYMBOLIC_LINK, relativePath);
      }
    }
    Path parent = target.getParent();
    if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
      return; // reported as a missing directory by the caller
    }
    try {
      if (!parent.toRealPath().startsWith(root.toRealPath())) {
        throw new WriteRefusedException(Problem.SYMBOLIC_LINK, relativePath);
      }
    } catch (IOException e) {
      throw new WriteRefusedException(Problem.SYMBOLIC_LINK, relativePath);
    }
  }

  private Path backup(Path target, UUID projectId) {
    Path folder =
        dataDirectory
            .backupsDirectory()
            .resolve("files")
            .resolve(projectId == null ? "exports" : projectId.toString());
    try {
      Files.createDirectories(folder);
      // The random part keeps two backups of the same file in the same millisecond apart.
      String unique = UUID.randomUUID().toString().substring(0, 8);
      Path copy =
          folder.resolve(STAMP.format(clock.instant()) + "-" + unique + "-" + target.getFileName());
      Files.copy(target, copy, LinkOption.NOFOLLOW_LINKS);
      return copy;
    } catch (IOException e) {
      throw new UncheckedIOException("Could not back up " + target.getFileName(), e);
    }
  }

  static String hashOf(Path file) {
    try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] buffer = new byte[64 * 1024];
      int read;
      while ((read = in.read(buffer)) > 0) {
        digest.update(buffer, 0, read);
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + file.getFileName(), e);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  public static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  public static String sha256(String text) {
    return sha256(text.getBytes(StandardCharsets.UTF_8));
  }
}
