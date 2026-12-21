package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.memory.SearchResult;
import java.util.List;

/**
 * The {@code SearchResult} schema: the notes a lexical search found, best first.
 *
 * @param terms the words looked up, lowercased and without accents: what a client may highlight
 */
public record SearchResultView(List<String> terms, List<SearchHitView> hits) {

  public static SearchResultView of(SearchResult result) {
    return new SearchResultView(
        result.terms(), result.hits().stream().map(SearchHitView::of).toList());
  }

  /**
   * The {@code SearchHit} schema.
   *
   * @param score BM25 score: only comparable between hits of the same search
   * @param snippet one line of the body around a term; untrusted text
   */
  public record SearchHitView(NoteView note, double score, String snippet) {

    static SearchHitView of(SearchResult.Hit hit) {
      return new SearchHitView(NoteView.of(hit.note()), hit.score(), hit.snippet());
    }
  }
}
