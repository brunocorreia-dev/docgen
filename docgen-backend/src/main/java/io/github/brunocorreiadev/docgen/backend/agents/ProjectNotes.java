package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException;
import io.github.brunocorreiadev.docgen.backend.memory.MemorySearch;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteDetail;
import io.github.brunocorreiadev.docgen.backend.memory.NoteOrigin;
import io.github.brunocorreiadev.docgen.backend.memory.SearchResult;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Reads the memory for the agents. Only active notes are found, so a proposal nobody approved never
 * reaches a model as knowledge. A note is the user's own text and may hold a secret: it goes
 * through the same redactor as the files.
 */
@Component
class ProjectNotes {

  private static final int MAX_NOTES = 5;

  private final MemoryService memory;

  ProjectNotes(MemoryService memory) {
    this.memory = memory;
  }

  /**
   * @param title for the model: the note's category and title
   * @param body without secrets, cut to fit
   */
  record Note(UUID id, String contentHash, String title, String body) {}

  /**
   * The best notes that fit {@code maxTokens} together; empty for a text without words.
   *
   * @param taskId the task the agent works for. Its own report is left out: a review asked for
   *     later would take what the report says of the verifications for something true now
   */
  List<Note> find(UUID projectId, UUID taskId, String text, int maxTokens) {
    SearchResult result;
    try {
      result =
          memory.search(
              new MemorySearch(
                  TaskText.truncate(text, MemorySearch.MAX_TEXT_LENGTH),
                  projectId,
                  null,
                  MAX_NOTES + 1));
    } catch (MemoryException e) {
      if (e.reason() == MemoryException.Reason.INVALID_INPUT) {
        return List.of();
      }
      throw e;
    }
    List<Note> found = new ArrayList<>();
    int left = maxTokens;
    for (SearchResult.Hit hit : result.hits()) {
      if (found.size() == MAX_NOTES) {
        break;
      }
      if (hit.note().origin() == NoteOrigin.TASK && taskId.equals(hit.note().taskId())) {
        continue;
      }
      NoteDetail note;
      try {
        note = memory.get(hit.note().id());
      } catch (MemoryException e) {
        // Removed from the vault since the search: one note less, not a failed task.
        continue;
      }
      String category = note.info().category() == null ? "NOTE" : note.info().category().name();
      String title =
          TaskText.truncate(
              category + ": " + SecretRedactor.redact(note.info().title()).text(), 300);
      int room = left - ToolText.tokens(title) - ContextItem.BOUNDARY_TOKENS;
      if (room < 40) {
        break;
      }
      String body = ToolText.cut(SecretRedactor.redact(note.body()).text(), room);
      left = room - ToolText.tokens(body);
      found.add(new Note(note.info().id(), note.info().contentHash(), title, body));
    }
    return found;
  }
}
