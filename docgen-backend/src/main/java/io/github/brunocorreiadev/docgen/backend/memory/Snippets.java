package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.search.Terms;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The excerpt shown under a search hit: the first line of the body that contains a query term, cut
 * around the term. Taken from the note's own text, so it is as untrusted as the note.
 */
final class Snippets {

  static final int MAX_LENGTH = 200;

  /** How much text is kept before the term when a long line is cut. */
  private static final int LEAD = 60;

  // Letters, digits and the combining marks of decomposed accents: one word of the original text,
  // folded the same way as the index folds it.
  private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}\\p{M}]+");

  private Snippets() {}

  static String of(String body, Set<String> terms) {
    String fallback = null;
    for (String line : body.split("\n")) {
      if (line.isBlank()) {
        continue;
      }
      if (fallback == null) {
        fallback = line;
      }
      Matcher word = WORD.matcher(line);
      while (word.find()) {
        if (terms.contains(Terms.fold(word.group()))) {
          return cut(line, word.start());
        }
      }
    }
    return fallback == null ? "" : cut(fallback, 0);
  }

  private static String cut(String line, int at) {
    String text = visible(line.strip());
    at = Math.max(0, at - (line.length() - line.stripLeading().length()));
    int start = 0;
    if (text.length() > MAX_LENGTH && at > LEAD) {
      start = Math.min(at - LEAD, text.length() - MAX_LENGTH);
      if (Character.isLowSurrogate(text.charAt(start))) {
        start++;
      }
    }
    String cut = NoteText.truncate(text.substring(start), MAX_LENGTH);
    return (start > 0 ? "…" : "") + cut + (start + cut.length() < text.length() ? "…" : "");
  }

  /** Control and invisible format characters become spaces: an excerpt is shown, not executed. */
  private static String visible(String text) {
    StringBuilder out = new StringBuilder(text.length());
    text.codePoints()
        .forEach(c -> {
          int type = Character.getType(c);
          boolean hidden = type == Character.CONTROL || (type == Character.FORMAT && c != 0x200D);
          if (hidden) {
            // One space per char, so positions found in the original line still hold.
            out.repeat(' ', Character.charCount(c));
          } else {
            out.appendCodePoint(c);
          }
        });
    return out.toString();
  }
}
