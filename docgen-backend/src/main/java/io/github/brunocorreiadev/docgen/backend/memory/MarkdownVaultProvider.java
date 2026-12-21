package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.platform.FileNames;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Notes as Markdown files in the {@code DocGen/} namespace of the connected vault (ADR 0016, target
 * architecture §7.2). The file is the note: frontmatter with DocGen's keys, then the body, readable
 * and editable in Obsidian or any editor, without Obsidian running.
 *
 * <p>Every write goes through {@link AuthorizedWriter#writeToVault}, which confines it to the
 * namespace, refuses links and replaces the file atomically. A file is replaced only if it is still
 * the file DocGen last read or wrote (its hash): when the user changed it meanwhile, the write is
 * refused with {@code NOTE_CONFLICT} and the user's text stays. Lines of the frontmatter that are
 * not DocGen's, such as Obsidian's {@code tags}, are written back unchanged.
 */
@Component
class MarkdownVaultProvider implements MemoryProvider {

  private final MemorySources sources;
  private final MemoryNoteRepository notes;
  private final AuthorizedWriter writer;
  private final MemoryProperties properties;

  MarkdownVaultProvider(
      MemorySources sources,
      MemoryNoteRepository notes,
      AuthorizedWriter writer,
      MemoryProperties properties) {
    this.sources = sources;
    this.notes = notes;
    this.writer = writer;
    this.properties = properties;
  }

  @Override
  public NoteStore store() {
    return NoteStore.VAULT;
  }

  @Override
  public Placement write(NoteDocument document, Placement current) {
    VaultState vault =
        sources
            .vault()
            .orElseThrow(() ->
                new MemoryException(
                    MemoryException.Reason.VAULT_NOT_CONNECTED, "no vault is connected"));
    Path root = available(vault);
    String path;
    String expected;
    List<String> preserved;
    if (current == null || current.store() == NoteStore.INTERNAL) {
      // A new file, named after the title once and for all (NoteFiles).
      String folder = document.content().category().folder(document.projectFolder());
      path =
          NoteFiles.newPath(
              folder,
              document.content().title(),
              p ->
                  notes.existsBySourceIdAndPath(vault.id(), p)
                      || Files.exists(root.resolve(p), LinkOption.NOFOLLOW_LINKS));
      expected = null;
      preserved = List.of();
    } else if (current.store() == NoteStore.VAULT && vault.id().equals(current.sourceId())) {
      path = current.path();
      expected = current.file().sha256();
      preserved = preservedLines(root, path, expected);
    } else {
      throw new MemoryException(
          MemoryException.Reason.NOTE_READ_ONLY, "the note is in a folder DocGen does not write");
    }

    String text =
        Frontmatter.render(document, NoteText.bodyHash(document.content().body()), preserved);
    String inNamespace = path.substring(NoteFiles.NAMESPACE.length() + 1);
    AuthorizedWriter.WriteResult result;
    try {
      result = writer.writeToVault(vault.namespace(), inNamespace, text, expected);
    } catch (WriteRefusedException e) {
      if (e.problem() == WriteRefusedException.Problem.CONFLICT) {
        throw new MemoryException(
            MemoryException.Reason.NOTE_CONFLICT, "the file changed outside DocGen: " + path);
      }
      throw new MemoryException(
          MemoryException.Reason.VAULT_UNAVAILABLE, "cannot write " + path + ": " + e.problem());
    } catch (UncheckedIOException e) {
      throw unavailable(e);
    }
    return new Placement(
        NoteStore.VAULT, vault.id(), path, VaultFiles.facts(result.path(), result.sha256()));
  }

  /**
   * The vault's folder, if it is still where it was connected: an unplugged disk, or a folder
   * replaced by a link to somewhere else, stops every write.
   */
  static Path available(VaultState vault) {
    requireUnicodeFileNames();
    try {
      Path real = vault.root().toRealPath();
      if (!real.equals(vault.root())
          || !Files.isDirectory(vault.namespace(), LinkOption.NOFOLLOW_LINKS)) {
        throw new MemoryException(
            MemoryException.Reason.VAULT_UNAVAILABLE, "the vault or its DocGen folder moved");
      }
      return real;
    } catch (IOException e) {
      throw unavailable(e);
    }
  }

  /**
   * Refuses the whole vault in a process that cannot express its file names, even if the names it
   * holds today are plain ASCII. A scan would take every accented name for another file: the notes
   * would leave the catalog, and the proposals to change them would go too. Refused here, the vault
   * is only out of reach: searches answer from the last scan and nothing is lost.
   */
  static void requireUnicodeFileNames() {
    if (!FileNames.unicode()) {
      throw new MemoryException(
          MemoryException.Reason.VAULT_UNAVAILABLE,
          "DocGen was started without a UTF-8 locale and cannot use file names with accents;"
              + " start it with LC_ALL=C.UTF-8");
    }
  }

  /**
   * The frontmatter lines of the current file that DocGen keeps, after checking the file's hash.
   */
  private List<String> preservedLines(Path root, String path, String expected) {
    try {
      VaultFiles.Read read = VaultFiles.read(root, path, properties.maxFileBytes());
      if (!read.facts().sha256().equals(expected)) {
        throw new MemoryException(
            MemoryException.Reason.NOTE_CONFLICT, "the file changed outside DocGen: " + path);
      }
      return Frontmatter.parse(read.text()).preservedLines();
    } catch (VaultFiles.Unreadable e) {
      throw new MemoryException(
          MemoryException.Reason.NOTE_CONFLICT, "the file is no longer a note: " + path);
    } catch (UncheckedIOException e) {
      if (e.getCause() instanceof NoSuchFileException) {
        throw new MemoryException(
            MemoryException.Reason.NOTE_CONFLICT, "the file was removed outside DocGen: " + path);
      }
      throw unavailable(e);
    }
  }

  // The detail names no absolute path: it reaches the API's error body and the logs.
  static MemoryException unavailable(Exception e) {
    return new MemoryException(
        MemoryException.Reason.VAULT_UNAVAILABLE,
        "the vault cannot be reached (" + e.getClass().getSimpleName() + ")");
  }
}
