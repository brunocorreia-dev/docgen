package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskException.Reason;
import java.util.regex.Pattern;

/**
 * Checks for text that comes from outside the Core: the user's request and comments, and everything
 * a model writes into a plan or a tool call. Text is stored as given; only its size and its control
 * characters are checked, so that nothing stored can rewrite a terminal line or hide content.
 */
public final class TaskText {

  private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,49}");

  private TaskText() {}

  /** Text of one or more lines: tabs and line breaks are fine, other control characters are not. */
  static String multiline(String value, int max, String field) {
    return check(value, max, field, true);
  }

  /** Text of one line, such as a title. */
  static String line(String value, int max, String field) {
    return check(value, max, field, false);
  }

  /** A stable upper-case code such as {@code ENGINE_UNAVAILABLE}. */
  static String code(String value, String field) {
    if (value == null || !CODE.matcher(value).matches()) {
      throw new TaskException(Reason.INVALID_INPUT, field + " must be an upper-case code");
    }
    return value;
  }

  /** {@code value} cut to {@code max} characters, without splitting a surrogate pair. */
  public static String truncate(String value, int max) {
    if (value == null || value.length() <= max) {
      return value;
    }
    int end = Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max;
    return value.substring(0, end);
  }

  /**
   * Text the Core reports but did not choose, such as an exception message: kept even when it is
   * not clean, with each refused character replaced by U+FFFD and the whole cut to {@code max}.
   */
  public static String clean(String value, int max) {
    if (value == null) {
      return null;
    }
    StringBuilder out = new StringBuilder(Math.min(value.length(), max));
    value.codePoints().forEach(c -> out.appendCodePoint(refused(c, true) ? 0xFFFD : c));
    return truncate(out.toString(), max);
  }

  private static String check(String value, int max, String field, boolean multiline) {
    if (value == null || value.isBlank()) {
      throw new TaskException(Reason.INVALID_INPUT, field + " is empty");
    }
    if (value.length() > max) {
      throw new TaskException(Reason.INVALID_INPUT, field + " is longer than " + max);
    }
    if (value.codePoints().anyMatch(c -> refused(c, multiline))) {
      throw new TaskException(Reason.INVALID_INPUT, field + " has control characters");
    }
    return value;
  }

  private static boolean refused(int c, boolean multiline) {
    if (multiline && (c == '\n' || c == '\r' || c == '\t')) {
      return false;
    }
    int type = Character.getType(c);
    // Control characters, and the invisible format characters (bidi overrides, zero-width) that
    // can make a text read differently from what it is. U+200D (zero-width joiner) stays: emoji
    // sequences need it and it cannot reorder text.
    return type == Character.CONTROL
        || (type == Character.FORMAT && c != 0x200D)
        || type == Character.SURROGATE
        || type == Character.LINE_SEPARATOR
        || type == Character.PARAGRAPH_SEPARATOR;
  }
}
