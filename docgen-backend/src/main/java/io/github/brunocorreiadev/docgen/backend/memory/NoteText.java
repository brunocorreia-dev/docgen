package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.search.Terms;

/**
 * Checks and normal forms for the text of a note. Text written through DocGen (by the user or an
 * agent) is checked; text read from the vault is only normalized, since refusing it would hide the
 * user's own note.
 */
final class NoteText {

  /** Longest title, as {@code memory_note.title} and the contract's {@code NoteCreate.title}. */
  static final int MAX_TITLE_LENGTH = 200;

  /** Longest body written through DocGen: a note is knowledge, not a document. */
  static final int MAX_BODY_LENGTH = 100_000;

  private NoteText() {}

  /** A title of one line, without leading or trailing blanks. */
  static String title(String value) {
    if (value == null || value.isBlank()) {
      throw MemoryException.invalid("title is empty");
    }
    String title = value.strip();
    if (title.length() > MAX_TITLE_LENGTH) {
      throw MemoryException.invalid("title is longer than " + MAX_TITLE_LENGTH);
    }
    if (title.codePoints().anyMatch(c -> refused(c, false))) {
      throw MemoryException.invalid("title has control characters");
    }
    return title;
  }

  /** A Markdown body, with its line breaks normalized to {@code \n}. */
  static String body(String value) {
    if (value == null || value.isBlank()) {
      throw MemoryException.invalid("body is empty");
    }
    String body = lineBreaks(value);
    if (body.length() > MAX_BODY_LENGTH) {
      throw MemoryException.invalid("body is longer than " + MAX_BODY_LENGTH);
    }
    if (body.codePoints().anyMatch(c -> refused(c, true))) {
      throw MemoryException.invalid("body has control characters");
    }
    return body;
  }

  /**
   * {@code \r\n} and a lone {@code \r} become {@code \n}: a vault synchronized between Windows and
   * other systems must not look edited because of its line breaks.
   */
  static String lineBreaks(String text) {
    return text.indexOf('\r') < 0 ? text : text.replace("\r\n", "\n").replace('\r', '\n');
  }

  /**
   * The {@code docgen_hash} of a body: SHA-256 of its UTF-8 bytes, line breaks normalized and line
   * breaks at the end ignored. Many editors add a final line break on save; that alone must not
   * make a note look edited by the user.
   */
  static String bodyHash(String body) {
    return AuthorizedWriter.sha256(withoutTrailing(lineBreaks(body), '\n'));
  }

  /**
   * The text without the {@code last} characters at its end. A loop and not the expression {@code
   * "\n+$"}, which tries every character of a long run again: a file of blank lines in the vault
   * would hold the memory for minutes.
   */
  static String withoutTrailing(String text, char last) {
    int end = text.length();
    while (end > 0 && text.charAt(end - 1) == last) {
      end--;
    }
    return text.substring(0, end);
  }

  /**
   * The title folded for comparison (case, accents, punctuation and spacing ignored): "Autenticação
   * JWT" and "autenticacao jwt!" have the same key.
   */
  static String titleKey(String title) {
    String key = Terms.fold(title);
    return key.length() > MAX_TITLE_LENGTH ? key.substring(0, MAX_TITLE_LENGTH) : key;
  }

  /**
   * A title read from a file, made safe to show and store: control and invisible characters become
   * spaces, blanks are collapsed, and the result is cut to {@link #MAX_TITLE_LENGTH}. Not refused,
   * since refusing would hide the user's note; empty when nothing visible is left.
   */
  static String shown(String raw) {
    StringBuilder out = new StringBuilder(raw.length());
    raw.codePoints().forEach(c -> out.appendCodePoint(refused(c, false) ? ' ' : c));
    String collapsed = out.toString().replaceAll("\\s+", " ").strip();
    return truncate(collapsed, MAX_TITLE_LENGTH).strip();
  }

  /** Text read from a file, cut to {@code max} characters without splitting a surrogate pair. */
  static String truncate(String value, int max) {
    if (value.length() <= max) {
      return value;
    }
    int end = Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max;
    return value.substring(0, end);
  }

  private static boolean refused(int c, boolean multiline) {
    if (multiline && (c == '\n' || c == '\t')) {
      return false;
    }
    int type = Character.getType(c);
    // As for task text: control characters and the invisible format characters (bidi overrides,
    // zero-width) that make a text read differently from what it is. U+200D stays for emoji.
    return type == Character.CONTROL
        || (type == Character.FORMAT && c != 0x200D)
        || type == Character.SURROGATE
        || type == Character.LINE_SEPARATOR
        || type == Character.PARAGRAPH_SEPARATOR;
  }
}
