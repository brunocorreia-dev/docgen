package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Characters that make a text read differently from what it is: control characters, direction
 * overrides, zero-width and invisible letters (T-50, "Trojan Source"). A change may not add one,
 * because the user would approve something other than what they see.
 */
final class HiddenCharacters {

  private static final int ZERO_WIDTH_JOINER = 0x200D;
  private static final int EMOJI_VARIATION = 0xFE0F;

  private HiddenCharacters() {}

  /**
   * The first hidden character {@code after} has more of than {@code before}, as {@code U+202E}.
   * One that was already there may stay.
   */
  static Optional<String> added(String before, String after) {
    Map<Integer, Integer> allowed = count(before);
    for (Map.Entry<Integer, Integer> found : count(after).entrySet()) {
      if (found.getValue() > allowed.getOrDefault(found.getKey(), 0)) {
        return Optional.of("U+%04X".formatted(found.getKey()));
      }
    }
    return Optional.empty();
  }

  private static Map<Integer, Integer> count(String text) {
    Map<Integer, Integer> counts = new HashMap<>();
    int previous = -1;
    for (int i = 0; i < text.length(); ) {
      int c = text.codePointAt(i);
      i += Character.charCount(c);
      int next = i < text.length() ? text.codePointAt(i) : -1;
      if (hidden(previous, c, next)) {
        counts.merge(c, 1, Integer::sum);
      }
      previous = c;
    }
    return counts;
  }

  private static boolean hidden(int previous, int c, int next) {
    if (c == '\n' || c == '\t') {
      return false;
    }
    if (c == '\r') {
      return next != '\n'; // On its own it sends the terminal back to the start of the line.
    }
    if (c == ZERO_WIDTH_JOINER) {
      // Part of an emoji such as a family; anywhere else it hides in a name.
      boolean afterEmoji = previous == EMOJI_VARIATION || (previous > 0 && emoji(previous));
      return !(afterEmoji && next > 0 && emoji(next));
    }
    return switch (Character.getType(c)) {
      case Character.CONTROL,
          Character.FORMAT,
          Character.SURROGATE,
          Character.LINE_SEPARATOR,
          Character.PARAGRAPH_SEPARATOR ->
          true;
      // Hangul fillers are letters, valid in an identifier, that show nothing.
      default -> c == 0x115F || c == 0x1160 || c == 0x3164 || c == 0xFFA0;
    };
  }

  /** Digits, '#' and '*' count as emoji in Unicode; not here. */
  private static boolean emoji(int c) {
    return c > 0xFF && Character.isEmoji(c);
  }
}
