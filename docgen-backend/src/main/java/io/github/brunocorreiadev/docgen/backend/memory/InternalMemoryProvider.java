package io.github.brunocorreiadev.docgen.backend.memory;

import org.springframework.stereotype.Component;

/**
 * The memory without a vault (D-39): the note's row in the encrypted database is its content, so
 * there is nothing to write elsewhere. Loose Markdown in the data folder was refused because it
 * would sit outside the encryption at rest (ADR 0008, problem S-01).
 */
@Component
class InternalMemoryProvider implements MemoryProvider {

  @Override
  public NoteStore store() {
    return NoteStore.INTERNAL;
  }

  @Override
  public Placement write(NoteDocument document, Placement current) {
    if (current != null && current.store() != NoteStore.INTERNAL) {
      throw new IllegalArgumentException("A note in " + current.store() + " is not kept here");
    }
    return Placement.INTERNAL;
  }
}
