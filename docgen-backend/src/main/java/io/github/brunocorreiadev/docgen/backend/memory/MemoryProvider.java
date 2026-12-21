package io.github.brunocorreiadev.docgen.backend.memory;

/**
 * Where the content of the notes DocGen writes is kept (ADR 0016, D-39). The note catalog in the
 * database is common to every provider, and so are search and controlled writing: a provider only
 * decides where an approved note's content goes and how it is written there.
 *
 * <p>Two providers exist: {@link InternalMemoryProvider} (the encrypted database, used while no
 * vault is connected) and {@code MarkdownVaultProvider} (Markdown files in the vault's {@code
 * DocGen/} namespace). Another store, such as another notes application, is one more
 * implementation. The interface stays package-private until a provider lives outside this package.
 */
interface MemoryProvider {

  NoteStore store();

  /**
   * Writes a managed note and returns where its content is now.
   *
   * @param current where the note is now, or null for a note not yet placed by this provider. A
   *     provider that keeps files refuses to replace a file that changed since {@code current} was
   *     recorded ({@link MemoryException.Reason#NOTE_CONFLICT}): the user's edit is never lost.
   */
  Placement write(NoteDocument document, Placement current);
}
