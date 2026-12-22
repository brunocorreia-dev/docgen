package io.github.brunocorreiadev.docgen.backend.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The tokenizer of every lexical search: the memory's notes (D-41) and the project's snippets
 * (D-46). A term is a run of letters and digits, folded so that a search does not depend on case or
 * accents: "Autenticação" and "autenticacao" are the same term, which matters for notes written in
 * Portuguese and searched from a keyboard without accents.
 *
 * <p>No stemming: "autenticação" and "autenticações" stay different terms. A stemmer per language
 * is a later refinement, decided with measurements (ADR 0016).
 */
public final class Terms {

  /** Longest term kept; also the size of {@code memory_index_term.term}. */
  public static final int MAX_TERM_LENGTH = 64;

  private static final Pattern MARKS = Pattern.compile("\\p{M}+");
  private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");

  /**
   * Words too common to tell notes apart, in the two languages of the project. Kept short on
   * purpose: BM25's IDF already gives little weight to common terms.
   */
  private static final Set<String> STOP_WORDS =
      Set.of(
          "a", "o", "as", "os", "um", "uma", "de", "da", "do", "das", "dos", "em", "no", "na",
          "nos", "nas", "e", "ou", "que", "para", "por", "com", "se", "ao", "the", "an", "and",
          "or", "of", "to", "in", "on", "for", "is", "it", "be", "with", "at", "by");

  private Terms() {}

  /**
   * Lower case, accents removed, every run of other characters turned into one space.
   *
   * <p>Accents written as separate marks go first: the normalizer sorts each run of marks, in time
   * that grows with the square of the run, and nothing here needs them sorted. What is left are the
   * few marks each accented letter decomposes to.
   */
  public static String fold(String text) {
    String bare = MARKS.matcher(text).replaceAll("");
    String decomposed = Normalizer.normalize(bare, Normalizer.Form.NFKD);
    String plain = MARKS.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT);
    return SEPARATORS.matcher(plain).replaceAll(" ").strip();
  }

  /** The terms of {@code text} in order, repeated as they occur; stop words left out. */
  public static List<String> of(String text) {
    List<String> terms = new ArrayList<>();
    String folded = fold(text);
    if (folded.isEmpty()) {
      return terms;
    }
    for (String word : folded.split(" ")) {
      if (word.isEmpty() || STOP_WORDS.contains(word)) {
        continue;
      }
      // A lone letter says nothing; a lone digit may ("fase 5").
      if (word.length() == 1 && !Character.isDigit(word.charAt(0))) {
        continue;
      }
      terms.add(truncate(word));
    }
    return terms;
  }

  /** At most {@link #MAX_TERM_LENGTH} chars, never half of a surrogate pair. */
  private static String truncate(String word) {
    if (word.length() <= MAX_TERM_LENGTH) {
      return word;
    }
    boolean split = Character.isHighSurrogate(word.charAt(MAX_TERM_LENGTH - 1));
    return word.substring(0, split ? MAX_TERM_LENGTH - 1 : MAX_TERM_LENGTH);
  }
}
