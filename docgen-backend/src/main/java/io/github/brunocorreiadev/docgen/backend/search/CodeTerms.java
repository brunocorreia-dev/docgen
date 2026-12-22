package io.github.brunocorreiadev.docgen.backend.search;

import java.util.List;

/**
 * {@link Terms} for source code: a name such as {@code RepositoryPathPolicy} gives itself and its
 * words, so a search for "path policy" finds it and a search for the whole name ranks it first.
 * Names with underscores or dashes are already split by {@link Terms}.
 */
public final class CodeTerms {

  private CodeTerms() {}

  public static List<String> of(String text) {
    return Terms.of(expand(text));
  }

  /** The text with the words of every camel-case name added after it, in one pass. */
  static String expand(String text) {
    StringBuilder out = new StringBuilder(text.length() + text.length() / 4);
    int i = 0;
    while (i < text.length()) {
      if (!Character.isLetterOrDigit(text.charAt(i))) {
        out.append(text.charAt(i++));
        continue;
      }
      int start = i;
      boolean humps = false;
      while (i < text.length() && Character.isLetterOrDigit(text.charAt(i))) {
        humps |= i > start && isHump(text, i);
        i++;
      }
      out.append(text, start, i);
      if (humps) {
        out.append(' ');
        for (int j = start; j < i; j++) {
          if (j > start && isHump(text, j)) {
            out.append(' ');
          }
          out.append(text.charAt(j));
        }
      }
    }
    return out.toString();
  }

  /** Whether a word starts here: the P of {@code pathPolicy}, the S of {@code HTTPServer}. */
  private static boolean isHump(String text, int i) {
    if (!Character.isUpperCase(text.charAt(i))) {
      return false;
    }
    boolean afterLower = !Character.isUpperCase(text.charAt(i - 1));
    boolean beforeLower = i + 1 < text.length() && Character.isLowerCase(text.charAt(i + 1));
    return afterLower || beforeLower;
  }
}
