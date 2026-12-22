package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.memory.NoteInfo;
import java.util.Objects;
import java.util.UUID;

/**
 * The {@code Note} schema: a note without its body, as lists and search hits show it.
 *
 * <p>{@code contentHash} is what a client sends back as {@code baseHash} when it updates the note:
 * the Core refuses the update if the note changed since ({@code NOTE_CONFLICT}).
 */
public record NoteView(
    String id,
    String store,
    String state,
    String category,
    String projectId,
    String title,
    String origin,
    String taskId,
    boolean managed,
    boolean editedOutside,
    String path,
    String contentHash,
    String revisionOf,
    String createdAt,
    String updatedAt) {

  public static NoteView of(NoteInfo note) {
    return new NoteView(
        note.id().toString(),
        note.store().name(),
        note.state().name(),
        note.category() == null ? null : note.category().name(),
        text(note.projectId()),
        note.title(),
        note.origin().name(),
        text(note.taskId()),
        note.managed(),
        note.editedOutside(),
        note.path(),
        note.contentHash(),
        text(note.revisionOf()),
        note.createdAt().toString(),
        note.updatedAt().toString());
  }

  static String text(UUID id) {
    return Objects.toString(id, null);
  }
}
