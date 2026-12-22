package io.github.brunocorreiadev.docgen.backend.files;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

  /**
   * Header and footer of a private key block (PEM, OpenSSH, PGP). Blocks are found by {@link
   * #redactKeyBlocks}, not by one expression with a back reference: that one scanned the rest of
   * the text again for every header without a footer, so a file full of headers took quadratic
   * time.
   */
  private static final Pattern KEY_BEGIN =
      Pattern.compile("-----BEGIN ([A-Z0-9 ]{0,40})PRIVATE KEY(?: BLOCK)?-----");

  private static final Pattern KEY_END =
      Pattern.compile("-----END ([A-Z0-9 ]{0,40})PRIVATE KEY(?: BLOCK)?-----");

  private static final List<Rule> RULES =
      List.of(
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
    Redaction keys = redactKeyBlocks(text);
    String current = keys.text();
    int count = keys.count();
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

  /**
   * Replaces every private key block, from its header to the next footer with the same label, in
   * time linear in the text: the footers are listed once, then each header looks up the first one
   * after it.
   */
  static Redaction redactKeyBlocks(String text) {
    if (!text.contains("PRIVATE KEY")) {
      return new Redaction(text, 0);
    }
    Map<String, List<int[]>> footers = new HashMap<>();
    Matcher end = KEY_END.matcher(text);
    while (end.find()) {
      footers
          .computeIfAbsent(end.group(1), label -> new ArrayList<>())
          .add(new int[] {end.start(), end.end()});
    }
    if (footers.isEmpty()) {
      return new Redaction(text, 0);
    }
    StringBuilder out = new StringBuilder(text.length());
    Matcher begin = KEY_BEGIN.matcher(text);
    int last = 0;
    int count = 0;
    int from = 0;
    while (from < text.length() && begin.find(from)) {
      int[] footer = firstFrom(footers.get(begin.group(1)), begin.end());
      if (footer == null) {
        from = begin.end();
        continue;
      }
      out.append(text, last, begin.start()).append(PLACEHOLDER);
      // The block's line breaks stay, so the lines after it keep the numbers they have on disk: a
      // snippet names its lines (D-46).
      for (int i = begin.start(); i < footer[1]; i++) {
        if (text.charAt(i) == '\n') {
          out.append('\n');
        }
      }
      last = footer[1];
      from = footer[1];
      count++;
    }
    if (count == 0) {
      return new Redaction(text, 0);
    }
    out.append(text, last, text.length());
    return new Redaction(out.toString(), count);
  }

  /** The first footer that starts at {@code position} or later; footers are in text order. */
  private static int[] firstFrom(List<int[]> footers, int position) {
    if (footers == null) {
      return null;
    }
    int low = 0;
    int high = footers.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (footers.get(middle)[0] < position) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low < footers.size() ? footers.get(low) : null;
  }

  /**
   * An environment variable named in place of the value: {@code $DB_PASSWORD} (upper case, as
   * environment variables are written) or {@code %DB_PASSWORD%}. A value that merely starts with
   * {@code $} or {@code %}, such as a bcrypt hash or a password, is still replaced.
   */
  private static final Pattern VARIABLE =
      Pattern.compile("\\$[A-Z_][A-Z0-9_]*|%[A-Za-z_][A-Za-z0-9_]*%");

  /** Code that reads the value from the environment or a secret store. */
  private static final Pattern REFERENCE =
      Pattern.compile(
          "(?:os\\.environ|os\\.getenv|process\\.env|System\\.getenv|ENV\\[|getenv\\(|env\\()");

  /** References to a secret kept elsewhere, not the secret itself. */
  static boolean isPlaceholder(String value) {
    return VARIABLE.matcher(value).matches()
        || value.equals(PLACEHOLDER)
        || value.startsWith("[REDACTED")
        || REFERENCE.matcher(value).lookingAt()
        || value.chars().allMatch(c -> c == '*' || c == 'x' || c == 'X' || c == '.');
  }
}
