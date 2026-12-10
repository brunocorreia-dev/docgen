package io.github.brunocorreiadev.docgen.backend.logging;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masks values that must never reach a log file: bearer tokens, the 256-bit internal engine token
 * and values of credential-like keys.
 *
 * <p>This is a best-effort safety net (threat T-09). Code must still avoid logging secrets.
 */
public final class SensitiveDataMasker {

  public static final String MASK = "****";

  private record Rule(Pattern pattern, String replacement) {}

  private static final List<Rule> RULES =
      List.of(
          // Authorization header schemes: Bearer <token>, Basic <credentials>
          new Rule(
              Pattern.compile("(?i)\\b((?:bearer|basic)\\s+)[A-Za-z0-9._~+/=-]+"), "$1" + MASK),
          // key=value or "key": "value" for credential-like keys
          new Rule(
              Pattern.compile(
                  "(?i)(\"?(?:token|password|passwd|secret|api[_-]?key)\"?"
                      + "\\s*[:=]\\s*\"?)[^\"\\s,;}]+"),
              "$1" + MASK),
          // Bare 64-hex-character tokens (internal engine token format)
          new Rule(Pattern.compile("\\b[0-9a-fA-F]{64}\\b"), MASK),
          // password in a URL: scheme://user:password@host
          new Rule(
              Pattern.compile("(?i)\\b([a-z][a-z0-9+.-]*://[^/\\s:@]+:)[^@\\s/]+@"),
              "$1" + MASK + "@"));

  private SensitiveDataMasker() {}

  /** Returns the text with sensitive values replaced by {@value #MASK}. */
  public static String mask(String text) {
    if (text == null || text.isEmpty()) {
      return text;
    }
    String result = text;
    for (Rule rule : RULES) {
      Matcher matcher = rule.pattern().matcher(result);
      result = matcher.replaceAll(rule.replacement());
    }
    return result;
  }
}
