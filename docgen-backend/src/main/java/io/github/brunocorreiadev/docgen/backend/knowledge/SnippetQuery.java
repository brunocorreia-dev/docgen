package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException.Reason;
import java.util.UUID;

/**
 * What to look for in a project and how much of it to bring back.
 *
 * @param text words, names of the code or a whole request
 * @param limit most snippets
 * @param maxTokens most context the snippets may take together, by the engine's estimate
 */
public record SnippetQuery(UUID projectId, String text, int limit, int maxTokens) {

  public static final int MAX_TEXT_LENGTH = 1_000;
  public static final int DEFAULT_LIMIT = 10;
  public static final int MAX_LIMIT = 50;
  public static final int DEFAULT_TOKENS = 4_000;
  public static final int MIN_TOKENS = 100;
  public static final int MAX_TOKENS = 32_000;

  /**
   * @throws KnowledgeException with {@code INVALID_QUERY} for a value out of range
   */
  public SnippetQuery {
    if (text == null || text.isBlank() || text.length() > MAX_TEXT_LENGTH) {
      throw invalid("the text must have 1 to " + MAX_TEXT_LENGTH + " characters");
    }
    if (limit < 1 || limit > MAX_LIMIT) {
      throw invalid("the limit must be 1 to " + MAX_LIMIT);
    }
    if (maxTokens < MIN_TOKENS || maxTokens > MAX_TOKENS) {
      throw invalid("the token budget must be " + MIN_TOKENS + " to " + MAX_TOKENS);
    }
  }

  private static KnowledgeException invalid(String detail) {
    return new KnowledgeException(Reason.INVALID_QUERY, detail);
  }
}
