package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Saves and removes catalog rows together with their terms, so the lexical index never disagrees
 * with the catalog. Used by the service and by the vault scan, inside their transactions.
 */
@Component
class NoteCatalog {

  private final MemoryNoteRepository notes;
  private final LexicalIndex index;

  NoteCatalog(MemoryNoteRepository notes, LexicalIndex index) {
    this.notes = notes;
    this.index = index;
  }

  /**
   * Saves a note and its terms. The row is flushed first: the terms refer to it, and the index
   * writes them with plain SQL in the same transaction.
   */
  MemoryNote save(MemoryNote note) {
    IndexedText text = IndexedText.of(note.title(), note.body());
    note.termCount(text.length());
    MemoryNote saved = notes.saveAndFlush(note);
    index.write(saved.id(), text);
    return saved;
  }

  /** Removes a row; its terms and the proposals to revise it go with it (foreign keys). */
  void remove(UUID id) {
    notes
        .findById(id)
        .ifPresent(note -> {
          notes.delete(note);
          notes.flush();
        });
  }
}
