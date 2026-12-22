package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetResult;
import java.util.List;

/** The {@code SnippetResult} schema: parts of the project's files that match, best first. */
public record SnippetResultView(
    List<String> terms, List<SnippetView> snippets, int tokens, boolean partial) {

  public static SnippetResultView of(SnippetResult result) {
    return new SnippetResultView(
        result.terms(),
        result.snippets().stream()
            .map(s ->
                new SnippetView(
                    s.path(),
                    s.startLine(),
                    s.endLine(),
                    s.language(),
                    s.label(),
                    s.text(),
                    s.tokens(),
                    s.score()))
            .toList(),
        result.tokens(),
        result.partial());
  }

  /**
   * The {@code Snippet} schema.
   *
   * @param text whole lines of the file, with secrets replaced; untrusted text
   */
  public record SnippetView(
      String path,
      int startLine,
      int endLine,
      String language,
      String label,
      String text,
      int tokens,
      double score) {}
}
