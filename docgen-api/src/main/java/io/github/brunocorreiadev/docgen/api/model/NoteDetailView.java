package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.memory.NoteDetail;
import io.github.brunocorreiadev.docgen.backend.memory.NoteInfo;

/**
 * The {@code NoteDetail} schema: every field of {@code Note} plus the body. Flat rather than {@code
 * {note, body}}, so the client reads {@code contentHash} and {@code body} from the same object it
 * edits.
 *
 * <p>The body is untrusted Markdown from the user, an agent or a file of the vault: show it as text
 * or sanitized Markdown, never as raw HTML.
 */
public record NoteDetailView(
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
    String updatedAt,
    String body) {

  public static NoteDetailView of(NoteDetail detail) {
    NoteInfo note = detail.info();
    NoteView view = NoteView.of(note);
    return new NoteDetailView(
        view.id(),
        view.store(),
        view.state(),
        view.category(),
        view.projectId(),
        view.title(),
        view.origin(),
        view.taskId(),
        view.managed(),
        view.editedOutside(),
        view.path(),
        view.contentHash(),
        view.revisionOf(),
        view.createdAt(),
        view.updatedAt(),
        detail.body());
  }
}
