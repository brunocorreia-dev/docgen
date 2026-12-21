package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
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
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Reads files of the vault. Everything read here is untrusted data (target architecture §7.3): a
 * file is read only when no element between the vault and the file is a link and its real place is
 * inside the vault, with a size limit and strict UTF-8.
 */
final class VaultFiles {

  private VaultFiles() {}

  /** A file's content and the facts to notice its next change. */
  record Read(String text, FileFacts facts) {}

  /** Why a file was not read; the scan counts these and goes on. */
  static final class Unreadable extends Exception {
    Unreadable(String reason) {
      super(reason, null, false, false);
    }
  }

  /**
   * Reads {@code relative} (vault-relative, '/'-separated) inside {@code root}.
   *
   * @throws Unreadable when the file is too large, not UTF-8, a link, or outside the vault
   * @throws UncheckedIOException when the vault cannot be read at all
   */
  static Read read(Path root, String relative, int maxBytes) throws Unreadable {
    Path file = inside(root, relative);
    byte[] bytes;
    try (InputStream in =
        Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
      bytes = in.readNBytes(maxBytes + 1);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + relative, e);
    }
    if (bytes.length > maxBytes) {
      throw new Unreadable("larger than " + maxBytes + " bytes");
    }
    String text;
    try {
      text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(bytes))
              .toString();
    } catch (CharacterCodingException e) {
      throw new Unreadable("not UTF-8 text");
    }
    return new Read(text, facts(file, AuthorizedWriter.sha256(bytes)));
  }

  /**
   * The facts of a file DocGen just wrote. The modification time is kept to the microsecond, the
   * precision of the database, so the next scan compares equal values.
   */
  static FileFacts facts(Path file, String sha256) {
    try {
      BasicFileAttributes attributes =
          Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      return new FileFacts(sha256, attributes.size(), modified(attributes));
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read the attributes of " + file.getFileName(), e);
    }
  }

  static Instant modified(BasicFileAttributes attributes) {
    return attributes.lastModifiedTime().toInstant().truncatedTo(ChronoUnit.MICROS);
  }

  /** The file, after checking that nothing on the way leaves the vault. */
  private static Path inside(Path root, String relative) throws Unreadable {
    Path file = root.resolve(relative).normalize();
    if (!file.startsWith(root) || file.equals(root)) {
      throw new Unreadable("outside the vault");
    }
    Path current = root;
    for (Path element : root.relativize(file)) {
      current = current.resolve(element);
      if (Files.isSymbolicLink(current)) {
        throw new Unreadable("a link");
      }
    }
    try {
      // A Windows junction is not a symbolic link to Java: the real path still says where it goes.
      if (!file.toRealPath().startsWith(root.toRealPath())) {
        throw new Unreadable("outside the vault");
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + relative, e);
    }
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
      throw new Unreadable("not a regular file");
    }
    return file;
  }
}
