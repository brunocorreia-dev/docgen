package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.UUID;

/**
 * A lexical search of the memory. Only ACTIVE notes are found: a proposal is not knowledge until
 * the user approves it (D-45).
 *
 * @param text words to look for, in any case and with or without accents
 * @param projectId null: every note; otherwise that project's notes and the global ones, which hold
 *     the user's preferences, principles and conventions for every project
 * @param category null for every category
 */
public record MemorySearch(String text, UUID projectId, MemoryCategory category, int limit) {

  public static final int MAX_TEXT_LENGTH = 500;
  public static final int DEFAULT_LIMIT = 10;
  public static final int MAX_LIMIT = 50;

  public MemorySearch {
    if (text == null || text.isBlank()) {
      throw MemoryException.invalid("the search text is empty");
    }
    if (text.length() > MAX_TEXT_LENGTH) {
      throw MemoryException.invalid("the search text is longer than " + MAX_TEXT_LENGTH);
    }
    if (limit < 1 || limit > MAX_LIMIT) {
      throw MemoryException.invalid("limit must be between 1 and " + MAX_LIMIT);
    }
  }

  public static MemorySearch of(String text) {
    return new MemorySearch(text, null, null, DEFAULT_LIMIT);
  }
}
