package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A page of the note list, newest change first. Every filter is exact: {@code projectId} lists the
 * notes of that project only (the search, unlike the list, adds the global notes).
 *
 * @param state null for every state
 * @param idPrefix only notes whose id starts with this text (case-insensitive; hex digits and
 *     dashes), for the short ids the CLI prints; null for every id
 * @param cursor from the previous page, or null for the first one
 */
public record NoteQuery(
    UUID projectId,
    MemoryCategory category,
    NoteState state,
    String idPrefix,
    int limit,
    String cursor) {

  public static final int DEFAULT_LIMIT = 20;
  public static final int MAX_LIMIT = 100;
  public static final int MAX_ID_PREFIX_LENGTH = 36;

  private static final Pattern ID_PREFIX =
      Pattern.compile("[0-9a-f-]{1," + MAX_ID_PREFIX_LENGTH + "}");

  public NoteQuery {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw MemoryException.invalid("limit must be between 1 and " + MAX_LIMIT);
    }
    if (idPrefix != null) {
      // Ids are stored as UUIDs and compared as their lowercase text; anything but hex digits and
      // dashes could only match nothing, or act as a LIKE wildcard.
      idPrefix = idPrefix.strip().toLowerCase(Locale.ROOT);
      if (!ID_PREFIX.matcher(idPrefix).matches()) {
        throw MemoryException.invalid(
            "idPrefix must be 1 to " + MAX_ID_PREFIX_LENGTH + " hex digits or dashes");
      }
    }
  }

  public static NoteQuery firstPage() {
    return new NoteQuery(null, null, null, null, DEFAULT_LIMIT, null);
  }

  public NoteQuery withIdPrefix(String prefix) {
    return new NoteQuery(projectId, category, state, prefix, limit, cursor);
  }

  public NoteQuery withLimit(int size) {
    return new NoteQuery(projectId, category, state, idPrefix, size, cursor);
  }
}
