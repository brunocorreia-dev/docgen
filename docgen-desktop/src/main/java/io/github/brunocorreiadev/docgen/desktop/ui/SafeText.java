package io.github.brunocorreiadev.docgen.desktop.ui;

/**
 * Text from a repository shown as a name (T-06). A file name can hold control characters, line
 * breaks or bidirectional overrides that make it look like another name ({@code
 * "invoice\u202Efdp.exe"} reads as "invoiceexe.pdf") or break the line it is shown on. Such
 * characters are shown as visible escapes instead, so the user sees what is really there.
 */
public final class SafeText {

  private static final int MAX_TICKS = 16;

  private SafeText() {}

  /**
   * The name with every invisible or layout-changing character replaced by {@code \}{@code uXXXX}:
   * control characters, line and paragraph separators, format characters (bidirectional marks,
   * zero-width characters, tags) and lone surrogates. Other characters, accents and scripts other
   * than Latin included, are kept.
   */
  public static String name(String text) {
    if (text == null) {
      return "";
    }
    StringBuilder out = null;
    int i = 0;
    while (i < text.length()) {
      int codePoint = text.codePointAt(i);
      int width = Character.charCount(codePoint);
      if (hidden(codePoint)) {
        if (out == null) {
          out = new StringBuilder(text.length() + 16).append(text, 0, i);
        }
        out.append(
            codePoint > 0xFFFF
                ? String.format("\\u{%X}", codePoint)
                : String.format("\\u%04X", codePoint));
      } else if (out != null) {
        out.appendCodePoint(codePoint);
      }
      i += width;
    }
    return out == null ? text : out.toString();
  }

  /**
   * The name as a Markdown code span: escaped as {@link #name}, between enough backticks that a
   * backtick in the name cannot close the span early and let the rest be read as Markdown.
   */
  public static String code(String text) {
    String safe = name(text);
    int longest = 0;
    int run = 0;
    for (int i = 0; i < safe.length(); i++) {
      run = safe.charAt(i) == '`' ? run + 1 : 0;
      longest = Math.max(longest, run);
    }
    if (longest >= MAX_TICKS) {
      safe = safe.replace("`", "\\u0060");
      longest = 0;
    }
    String fence = "`".repeat(longest + 1);
    // A space keeps a backtick at either end from joining the fence; the renderer strips it.
    String pad = safe.startsWith("`") || safe.endsWith("`") ? " " : "";
    return fence + pad + safe + pad + fence;
  }

  private static boolean hidden(int codePoint) {
    return switch (Character.getType(codePoint)) {
      case Character.CONTROL,
          Character.FORMAT,
          Character.LINE_SEPARATOR,
          Character.PARAGRAPH_SEPARATOR,
          Character.SURROGATE ->
          true;
      default -> false;
    };
  }
}
