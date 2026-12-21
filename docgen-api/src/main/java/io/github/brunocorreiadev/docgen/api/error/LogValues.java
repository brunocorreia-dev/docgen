package io.github.brunocorreiadev.docgen.api.error;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Request values made safe for the log.
 *
 * <p>The method and path of a request are chosen by the client, and some log lines are written
 * before the client is authenticated (a refused request). Written as they came, a line break would
 * let a client forge a log line of its own, and an escape or bidi control character could hide or
 * reorder what a terminal shows of the log (threat model, log injection). A valid HTTP method and
 * request target are printable ASCII (RFC 9110 and RFC 3986: anything else travels
 * percent-encoded), so every other character is replaced; a real request loses nothing.
 */
public final class LogValues {

  /**
   * Longest value written. Tomcat accepts a request line of up to 8 KiB; that many characters would
   * bury the rest of the line.
   */
  static final int MAX_LENGTH = 200;

  private LogValues() {}

  /** "{@code METHOD /path}" of {@code request}, for a log line; the query string is left out. */
  public static String requestLine(HttpServletRequest request) {
    return printable(request.getMethod()) + " " + printable(request.getRequestURI());
  }

  /**
   * {@code value} with every character outside printable ASCII replaced by {@code ?}, cut to
   * {@value #MAX_LENGTH} characters; {@code -} for {@code null}.
   */
  static String printable(String value) {
    if (value == null) {
      return "-";
    }
    String bounded = value.length() > MAX_LENGTH ? value.substring(0, MAX_LENGTH) + "..." : value;
    // An allow list, not a list of the characters to drop: what is not named here never reaches the
    // log, whatever a future client sends. This is also the form CodeQL recognises as a sanitizer.
    return bounded.replaceAll("[^\\x20-\\x7E]", "?");
  }
}
