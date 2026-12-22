package io.github.brunocorreiadev.docgen.backend.files;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException.Problem;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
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
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * The only way DocGen writes into a user's directory (EP05-T07, threat T-10).
 *
 * <p>A write needs, all at once: the user's confirmation for this write; for a repository, the
 * project's write permission; a relative target without {@code ..} that stays under the allowed
 * root; no symbolic link on the way; the existing directory; and the hash the user reviewed (absent
 * when the file must not exist yet), so that a file changed in the meantime is never overwritten.
 * The new content is written to a temporary file in the same directory and moved over the target
 * atomically.
 *
 * <p>No copy of the replaced file is made here: a copy in the data directory would be plain text
 * outside the encrypted database. A document applied to the repository keeps the file it replaces
 * as a version of the document, in the database, before calling this class (ADR 0010).
 */
@Service
public class AuthorizedWriter {

  private static final Logger log = LoggerFactory.getLogger(AuthorizedWriter.class);
  private static final Pattern SEGMENT = Pattern.compile("[^\\x00-\\x1f<>:\"|?*\\\\]{1,255}");
  private static final Pattern WINDOWS_RESERVED =
      Pattern.compile(
          "(?i)(?:CON|PRN|AUX|NUL|COM[0-9\u00B9\u00B2\u00B3]|LPT[0-9\u00B9\u00B2\u00B3])(?:\\..*)?");
  private final DataDirectory dataDirectory;
  private final List<Path> refusedExportTrees;
  private final ApplicationEventPublisher events;

  @Autowired
  AuthorizedWriter(DataDirectory dataDirectory, ApplicationEventPublisher events) {
    this(
        dataDirectory,
        RepositoryPathPolicy.sensitiveTrees(
            OperatingSystem.current(), Path.of(System.getProperty("user.home"))),
        events);
  }

  /** For tests without an application context: writes are not reported to an audit trail. */
  AuthorizedWriter(DataDirectory dataDirectory) {
    this(
        dataDirectory,
        RepositoryPathPolicy.sensitiveTrees(
            OperatingSystem.current(), Path.of(System.getProperty("user.home"))),
        event -> {});
  }

  /**
   * @param refusedExportTrees system and credential folders an export never goes into
   * @param events receives a {@link FileWritten} after each write, for the audit trail
   */
  AuthorizedWriter(
      DataDirectory dataDirectory,
      List<Path> refusedExportTrees,
      ApplicationEventPublisher events) {
    this.dataDirectory = dataDirectory;
    this.refusedExportTrees =
        refusedExportTrees.stream().map(AuthorizedWriter::realOrNormalized).toList();
    this.events = events;
  }

  /**
   * @param path the file written
   * @param sha256 hash of the new content
   */
  public record WriteResult(Path path, String sha256) {}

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
   * The permissions of the file, to put it back with once it is deleted; empty when there is no
   * file or the file system has no such permissions.
   */
  public Optional<Set<PosixFilePermission>> permissions(Path root, String relativePath) {
    ThreadGuard.requireNotUiThread("read permissions");
    Path target = resolve(root, relativePath);
    return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
        ? Optional.ofNullable(permissionsOf(target))
        : Optional.empty();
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
    requireWritable(project);
    WriteResult result = write(project.repositoryPath(), relativePath, content, expectedSha256);
    events.publishEvent(
        FileWritten.toRepository(
            project.id(), null, relativePath, result.sha256(), bytes(content)));
    return result;
  }

  /**
   * Writes one file of a change set the user approved (D-36). The rules of {@link
   * #writeToRepository} hold; besides them, missing folders are created, one at a time and never
   * through a link: a new class often needs a new package.
   *
   * @param taskId the task the change set belongs to, for the audit trail
   * @param expectedSha256 hash of the file the diff was made from, or {@code null} for a new file
   * @param permissions those the file had, when this puts a deleted file back; {@code null}
   *     otherwise, or when they are not known
   * @param approved whether the user approved the change set this file is in
   */
  public WriteResult writeChange(
      ProjectInfo project,
      UUID taskId,
      String relativePath,
      String content,
      String expectedSha256,
      Set<PosixFilePermission> permissions,
      boolean approved) {
    requireConfirmed(approved);
    requireWritable(project);
    Path root = project.repositoryPath();
    Path target = resolve(root, relativePath);
    createDirectories(root, target.getParent(), relativePath);
    WriteResult result = write(root, relativePath, content, expectedSha256, permissions);
    events.publishEvent(
        FileWritten.toRepository(
            project.id(), taskId, relativePath, result.sha256(), bytes(content)));
    return result;
  }

  /**
   * Deletes one file, with the user's approval of this deletion (D-36, D-48). Folders stay, even
   * when they end up empty.
   *
   * @param expectedSha256 hash of the content the user saw
   * @param approved whether the user approved the deletion
   * @return the permissions the file had, to put it back with; {@code null} where the file system
   *     has none
   */
  public Set<PosixFilePermission> deleteFromRepository(
      ProjectInfo project,
      UUID taskId,
      String relativePath,
      String expectedSha256,
      boolean approved) {
    requireConfirmed(approved);
    requireWritable(project);
    Path root = project.repositoryPath();
    Path target = resolve(root, relativePath);
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new WriteRefusedException(Problem.CONFLICT, relativePath);
    }
    if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new WriteRefusedException(Problem.NOT_A_FILE, relativePath);
    }
    if (!hashOf(target).equals(expectedSha256)) {
      throw new WriteRefusedException(Problem.CONFLICT, relativePath);
    }
    requireNoLink(root, target, relativePath);
    Set<PosixFilePermission> permissions = permissionsOf(target);
    try {
      Files.delete(target);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not delete " + relativePath, e);
    }
    log.info("deleted {} after confirmation", relativePath);
    events.publishEvent(FileWritten.deletion(project.id(), taskId, relativePath, expectedSha256));
    return permissions;
  }

  /**
   * Checks where a new file would go, before anything is written: the path is safe, has no link on
   * the way, and whatever exists of its folders is a folder.
   */
  public void requirePlace(Path root, String relativePath) {
    ThreadGuard.requireNotUiThread("check path");
    Path current = root;
    for (Path element : root.relativize(resolve(root, relativePath).getParent())) {
      current = current.resolve(element);
      if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)
          && !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
        throw new WriteRefusedException(Problem.NO_PARENT_DIRECTORY, relativePath);
      }
    }
  }

  private static void requireWritable(ProjectInfo project) {
    if (!project.repositoryWriteAllowed()) {
      throw new WriteRefusedException(Problem.WRITE_NOT_ALLOWED, project.name());
    }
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
    WriteResult result = write(real, fileName, content, expectedSha256);
    events.publishEvent(FileWritten.export(result.path(), result.sha256(), bytes(content)));
    return result;
  }

  /**
   * Writes a note of the memory into the {@code DocGen/} namespace of the connected vault (target
   * architecture, section 7.3). There is no confirmation per write: the memory decides which writes
   * the user authorized (D-45), and this method enforces where they may land. The same rules as for
   * a repository hold: relative target, no link on the way, the hash of the file DocGen last saw
   * (or none for a new file), atomic replacement. Missing folders under the namespace are created,
   * one at a time and never through a link.
   *
   * @param namespace real path of {@code <vault>/DocGen}, the only tree this method writes into
   * @param relativePath the note's path inside the namespace, '/'-separated
   * @param expectedSha256 hash of the file as DocGen last read or wrote it, or {@code null} if the
   *     file must not exist yet
   */
  public WriteResult writeToVault(
      Path namespace, String relativePath, String content, String expectedSha256) {
    ThreadGuard.requireNotUiThread("write vault note");
    if (!namespace.isAbsolute()
        || Files.isSymbolicLink(namespace)
        || !Files.isDirectory(namespace, LinkOption.NOFOLLOW_LINKS)) {
      throw new WriteRefusedException(Problem.NO_PARENT_DIRECTORY, "vault namespace");
    }
    Path target = resolve(namespace, relativePath);
    createDirectories(namespace, target.getParent(), relativePath);
    WriteResult result = write(namespace, relativePath, content, expectedSha256);
    events.publishEvent(FileWritten.toVault(result.path(), result.sha256(), bytes(content)));
    return result;
  }

  /** Creates the folders between {@code root} and {@code directory}, refusing any link. */
  private static void createDirectories(Path root, Path directory, String relativePath) {
    Path current = root;
    for (Path element : root.relativize(directory)) {
      current = current.resolve(element);
      if (Files.isSymbolicLink(current)) {
        throw new WriteRefusedException(Problem.SYMBOLIC_LINK, relativePath);
      }
      if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
        try {
          Files.createDirectory(current);
        } catch (FileAlreadyExistsException e) {
          // Created in the meantime; checked below like any existing folder.
        } catch (IOException e) {
          throw new UncheckedIOException("Could not create a folder for " + relativePath, e);
        }
      }
      if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
        throw new WriteRefusedException(Problem.NO_PARENT_DIRECTORY, relativePath);
      }
    }
  }

  private static long bytes(String content) {
    return content.getBytes(StandardCharsets.UTF_8).length;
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

  private WriteResult write(Path root, String relativePath, String content, String expectedSha256) {
    return write(root, relativePath, content, expectedSha256, null);
  }

  /**
   * @param permissions permissions of a file that is put back, or {@code null} for those of the
   *     file it replaces (a script stays executable) or, for a new one, those the system gives
   */
  private WriteResult write(
      Path root,
      String relativePath,
      String content,
      String expectedSha256,
      Set<PosixFilePermission> permissions) {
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

    byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
    Path temporary = null;
    try {
      temporary = createTemporary(parent);
      // Before the content: a private file must not be readable by others even for a moment.
      Set<PosixFilePermission> wanted =
          permissions != null ? permissions : exists ? permissionsOf(target) : null;
      if (wanted != null) {
        Files.setPosixFilePermissions(temporary, wanted);
      }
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
    return new WriteResult(target, sha256(bytes));
  }

  /**
   * An empty hidden file next to the target, with the permissions any new file of the user gets.
   * {@link Files#createTempFile} would give it to the owner only, and the move would keep that.
   */
  private static Path createTemporary(Path parent) throws IOException {
    while (true) {
      Path file = parent.resolve(".docgen-" + UUID.randomUUID() + ".tmp");
      try {
        return Files.createFile(file);
      } catch (FileAlreadyExistsException e) {
        // Somebody else's file: try another name.
      }
    }
  }

  /** The permissions of a file, or {@code null} where the file system has no such thing. */
  private static Set<PosixFilePermission> permissionsOf(Path file) {
    PosixFileAttributeView view =
        Files.getFileAttributeView(file, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    if (view == null) {
      return null;
    }
    try {
      return view.readAttributes().permissions();
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read the permissions of a file", e);
    }
  }

  /** Longest repository-relative path accepted, the size of {@code document.target_path}. */
  public static final int MAX_RELATIVE_PATH_LENGTH = 1000;

  /**
   * Whether {@code relativePath} has the shape every write and hash of this class accepts:
   * relative, without {@code .} or {@code ..} segments, each name valid on every supported system.
   * Checks the text only, without touching the disk: for paths that arrive as data (a plan, a
   * checkpoint) before anything is read or written. Both separators are accepted, as for a write.
   */
  public static boolean isValidRelativePath(String relativePath) {
    if (relativePath == null
        || relativePath.isBlank()
        || relativePath.length() > MAX_RELATIVE_PATH_LENGTH) {
      return false;
    }
    String normalized = relativePath.replace('\\', '/');
    if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")) {
      return false;
    }
    for (String segment : normalized.split("/", -1)) {
      if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || !validName(segment)) {
        return false;
      }
    }
    return true;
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
