package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.search.Terms;
import java.util.HashMap;
import java.util.Map;

/**
 * What the lexical index keeps of a note: each term's frequency and the note's length in terms. The
 * title counts {@link #TITLE_WEIGHT} times, a simple form of field weighting: a note titled
 * "Autenticação JWT" is about authentication more than one that mentions it in passing.
 */
record IndexedText(Map<String, Integer> frequencies, int length) {

  static final int TITLE_WEIGHT = 3;

  IndexedText {
    frequencies = Map.copyOf(frequencies);
  }

  static IndexedText of(String title, String body) {
    Map<String, Integer> frequencies = new HashMap<>();
    int length = 0;
    for (String term : Terms.of(title)) {
      frequencies.merge(term, TITLE_WEIGHT, Integer::sum);
      length += TITLE_WEIGHT;
    }
    for (String term : Terms.of(body)) {
      frequencies.merge(term, 1, Integer::sum);
      length++;
    }
    return new IndexedText(frequencies, length);
  }
}
