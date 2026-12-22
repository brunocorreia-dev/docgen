package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.util.List;

/**
 * The parts of a project that best match a search, within a token budget.
 *
 * @param terms the words looked up, folded
 * @param snippets best first
 * @param tokens what the snippets take together, with their paths
 * @param partial whether part of the repository was too large to be searched
 */
public record SnippetResult(
    List<String> terms, List<Snippet> snippets, int tokens, boolean partial) {

  public SnippetResult {
    terms = List.copyOf(terms);
    snippets = List.copyOf(snippets);
  }

  /**
   * Consecutive lines of one file, with secrets already replaced. Untrusted text: it goes to a
   * model as quoted data, never as an instruction.
   *
   * @param startLine first line in the file, counted from 1
   * @param endLine last line, included
   * @param language by file name, or null
   * @param label the section's heading or the first declaration, or null
   * @param score only comparable inside one result
   */
  public record Snippet(
      String path,
      int startLine,
      int endLine,
      String language,
      String label,
      String text,
      int tokens,
      double score) {}
}
