package io.github.brunocorreiadev.docgen.backend.memory;

import java.time.Instant;
import java.util.UUID;

/**
 * Everything a provider needs to write a managed note: its content and the facts of the frontmatter
 * (target architecture, section 7.2).
 *
 * @param projectFolder the folder of the note's project in the vault; null without a project
 */
record NoteDocument(
    UUID id,
    NoteContent content,
    String projectFolder,
    NoteOrigin origin,
    UUID taskId,
    Instant created,
    Instant updated) {

  static NoteDocument of(MemoryNote note, String projectFolder) {
    return new NoteDocument(
        note.id(),
        note.contentOf(),
        projectFolder,
        note.origin(),
        note.taskId(),
        note.createdAt(),
        note.updatedAt());
  }
}
