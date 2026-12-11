package io.github.brunocorreiadev.docgen.backend.files;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces values that look like secrets before file contents leave the guardian (EP05-T04).
 *
 * <p>Best effort by nature: patterns cover private keys, well-known token formats, credentials in
 * URLs and assignments to names such as {@code password} or {@code api_key}. Anything they miss is
 * still visible to the user in the context report, which lists every file that is sent.
 */
public final class SecretRedactor {

  public static final String PLACEHOLDER = "[REDACTED]";

  /** The redacted text and how many values were replaced. */
  public record Redaction(String text, int count) {}

  private record Rule(Pattern pattern, int group) {}

  private static final List<Rule> RULES =
      List.of(
          // Whole private key blocks (PEM, OpenSSH, PGP).
          new Rule(
              Pattern.compile(
                  "-----BEGIN ([A-Z0-9 ]*)PRIVATE KEY( BLOCK)?-----[\\s\\S]*?"
                      + "-----END \\1PRIVATE KEY( BLOCK)?-----"),
              0),
          // Cloud and service tokens with a recognizable shape.
          new Rule(Pattern.compile("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b"), 0),
          new Rule(Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{36,}\\b"), 0),
          new Rule(Pattern.compile("\\bgithub_pat_[A-Za-z0-9_]{40,}\\b"), 0),
          new Rule(Pattern.compile("\\bglpat-[A-Za-z0-9_-]{20,}\\b"), 0),
          new Rule(Pattern.compile("\\bxox[abposr]-[A-Za-z0-9-]{10,}\\b"), 0),
          new Rule(Pattern.compile("\\bAIza[0-9A-Za-z_-]{35}\\b"), 0),
          new Rule(Pattern.compile("\\b[rs]k_(?:live|test)_[0-9A-Za-z]{16,}\\b"), 0),
          new Rule(Pattern.compile("\\bsk-[A-Za-z0-9_-]{20,}\\b"), 0),
          new Rule(Pattern.compile("\\bnpm_[A-Za-z0-9]{36}\\b"), 0),
          // JSON Web Tokens.
          new Rule(
              Pattern.compile(
                  "\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b"),
              0),
          // Authorization headers.
          new Rule(Pattern.compile("(?i)\\b(?:bearer|basic)\\s+([A-Za-z0-9._~+/-]{16,}=*)"), 1),
          // Passwords inside URLs: scheme://user:password@host
          new Rule(Pattern.compile("\\b[a-zA-Z][a-zA-Z0-9+.-]*://[^\\s:/@]+:([^\\s@/]{3,})@"), 1),
          // Assignments and key-value pairs with a secret-like name. The value class stops at
          // quotes, separators and parentheses (a method call is not a secret), and possessive
          // matching keeps a call such as getToken() from matching a shorter prefix.
          new Rule(
              Pattern.compile(
                  "(?i)(?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key|"
                      + "private[_-]?key|client[_-]?secret|auth[_-]?token|credentials?)"
                      + "[A-Za-z0-9_.-]*[\"']?\\s*[:=]\\s*[\"']?([^\\s\"'`,;(){}<>]{6,}+)(?![(])"),
              1));

  private SecretRedactor() {}

  public static Redaction redact(String text) {
    String current = text;
    int count = 0;
    for (Rule rule : RULES) {
      Matcher matcher = rule.pattern().matcher(current);
      StringBuilder out = new StringBuilder(current.length());
      int last = 0;
      boolean changed = false;
      while (matcher.find()) {
        int start = matcher.start(rule.group());
        int end = matcher.end(rule.group());
        String value = current.substring(start, end);
        if (rule.group() > 0 && isPlaceholder(value)) {
          continue;
        }
        out.append(current, last, start).append(PLACEHOLDER);
        last = end;
        count++;
        changed = true;
      }
      if (changed) {
        out.append(current, last, current.length());
        current = out.toString();
      }
    }
    return new Redaction(current, count);
  }

  /** Code that reads the value from the environment or a secret store. */
  private static final Pattern REFERENCE =
      Pattern.compile(
          "(?:os\\.environ|os\\.getenv|process\\.env|System\\.getenv|ENV\\[|getenv\\(|env\\()");

  /** References to a secret kept elsewhere, not the secret itself. */
  private static boolean isPlaceholder(String value) {
    return value.startsWith("${")
        || value.startsWith("$")
        || value.startsWith("{{")
        || value.startsWith("%")
        || value.equals(PLACEHOLDER)
        || value.startsWith("[REDACTED")
        || REFERENCE.matcher(value).lookingAt()
        || value.chars().allMatch(c -> c == '*' || c == 'x' || c == 'X' || c == '.');
  }
}
