package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.List;

/**
 * The notes a search found, best first.
 *
 * @param terms the terms looked up, folded: what a client may highlight
 */
public record SearchResult(List<String> terms, List<Hit> hits) {

  public SearchResult {
    terms = List.copyOf(terms);
    hits = List.copyOf(hits);
  }

  /**
   * One note found.
   *
   * @param score BM25 score; only meaningful to compare hits of the same search
   * @param snippet the first line of the body with a term, cut around it; untrusted text
   */
  public record Hit(NoteInfo note, double score, String snippet) {}
}
