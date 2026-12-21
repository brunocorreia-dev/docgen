package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.Objects;
import java.util.UUID;

/**
 * Where a note's content is.
 *
 * @param sourceId for a file: the vault or folder it is in
 * @param path for a file: its path relative to the vault, '/'-separated
 * @param file for a file: the file as DocGen last read or wrote it
 */
record Placement(NoteStore store, UUID sourceId, String path, FileFacts file) {

  static final Placement INTERNAL = new Placement(NoteStore.INTERNAL, null, null, null);

  Placement {
    Objects.requireNonNull(store, "store");
    if ((store == NoteStore.INTERNAL) != (path == null)) {
      throw new IllegalArgumentException("A file placement needs a path, and only a file has one");
    }
  }

  static Placement of(MemoryNote note) {
    if (note.store() == NoteStore.INTERNAL) {
      return INTERNAL;
    }
    return new Placement(
        note.store(),
        note.sourceId(),
        note.path(),
        new FileFacts(note.fileHash(), note.fileSize(), note.fileModified()));
  }
}
