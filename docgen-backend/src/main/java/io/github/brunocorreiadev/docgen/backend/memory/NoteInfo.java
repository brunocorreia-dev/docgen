package io.github.brunocorreiadev.docgen.backend.memory;

import java.time.Instant;
import java.util.UUID;

/**
 * A note as the rest of the application sees it, without its body.
 *
 * @param category null for a note DocGen does not manage
 * @param path for a note kept in the vault: its path relative to the vault, '/'-separated
 * @param managed whether DocGen wrote the note and may update it
 * @param editedOutside whether the user changed a managed note outside DocGen since DocGen last
 *     wrote it: DocGen never overwrites such a change without the user's approval
 * @param contentHash SHA-256 of the body; an update names the hash it was made against
 * @param revisionOf for a proposed revision: the note it would change
 */
public record NoteInfo(
    UUID id,
    NoteStore store,
    NoteState state,
    MemoryCategory category,
    UUID projectId,
    String title,
    NoteOrigin origin,
    UUID taskId,
    boolean managed,
    boolean editedOutside,
    String path,
    String contentHash,
    UUID revisionOf,
    Instant createdAt,
    Instant updatedAt) {

  static NoteInfo of(MemoryNote note) {
    return new NoteInfo(
        note.id(),
        note.store(),
        note.state(),
        note.category(),
        note.projectId(),
        note.title(),
        note.origin(),
        note.taskId(),
        note.isManaged(),
        note.editedOutside(),
        note.path(),
        note.bodyHash(),
        note.revisionOf(),
        note.createdAt(),
        note.updatedAt());
  }
}
