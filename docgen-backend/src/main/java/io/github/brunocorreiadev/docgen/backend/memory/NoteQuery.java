package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.UUID;

/**
 * A page of the note list, newest change first. Every filter is exact: {@code projectId} lists the
 * notes of that project only (the search, unlike the list, adds the global notes).
 *
 * @param state null for every state
 * @param cursor from the previous page, or null for the first one
 */
public record NoteQuery(
    UUID projectId, MemoryCategory category, NoteState state, int limit, String cursor) {

  public static final int DEFAULT_LIMIT = 20;
  public static final int MAX_LIMIT = 100;

  public NoteQuery {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw MemoryException.invalid("limit must be between 1 and " + MAX_LIMIT);
    }
  }

  public static NoteQuery firstPage() {
    return new NoteQuery(null, null, null, DEFAULT_LIMIT, null);
  }
}
