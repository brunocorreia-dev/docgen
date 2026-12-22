package io.github.brunocorreiadev.docgen.backend.executions;

/** How the lines of a text end. */
enum LineEndings {
  LF,
  CRLF,
  MIXED;

  /** {@code LF} for a text of one line. */
  static LineEndings of(String text) {
    boolean lf = false;
    boolean crlf = false;
    for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i + 1)) {
      if (i > 0 && text.charAt(i - 1) == '\r') {
        crlf = true;
      } else {
        lf = true;
      }
    }
    return crlf ? (lf ? MIXED : CRLF) : LF;
  }
}
