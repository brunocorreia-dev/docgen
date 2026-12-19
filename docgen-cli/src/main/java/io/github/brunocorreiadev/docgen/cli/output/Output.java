package io.github.brunocorreiadev.docgen.cli.output;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes what a command produces: results on standard output, messages on standard error.
 *
 * <p>Two formats. Text is for people: tables, short labels, colors when the terminal allows them.
 * JSON is for scripts: one document per command, with the same field names as the API schemas in
 * {@code docs/api/openapi.yaml}, so a script can move from the CLI to the API without remapping.
 *
 * <p>Repository content and file names are untrusted (threat model T-33): every value printed as
 * text goes through {@link #safe(String)}, so a file name with terminal escape sequences cannot
 * rewrite the screen. JSON needs no such step because the serializer escapes control characters.
 */
public final class Output {

  private static final JsonMapper JSON =
      JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

  private static final String RESET = "\u001B[0m";

  /** Text styles the CLI uses; each maps to one ANSI sequence. */
  public enum Style {
    BOLD("\u001B[1m"),
    FAINT("\u001B[2m"),
    GREEN("\u001B[32m"),
    YELLOW("\u001B[33m"),
    RED("\u001B[31m");

    private final String sequence;

    Style(String sequence) {
      this.sequence = sequence;
    }
  }

  private final PrintWriter out;
  private final PrintWriter err;
  private final boolean json;
  private final boolean color;

  public Output(PrintWriter out, PrintWriter err, boolean json, boolean color) {
    this.out = Objects.requireNonNull(out, "out");
    this.err = Objects.requireNonNull(err, "err");
    this.json = json;
    this.color = color;
  }

  /** Whether the user asked for {@code --output json}. */
  public boolean json() {
    return json;
  }

  /** Writes the value as one JSON document on standard output. */
  public void json(Object value) {
    out.println(JSON.writeValueAsString(value));
    out.flush();
  }

  /** Writes one line of text on standard output, made safe. */
  public void line(String text) {
    print(safe(text));
  }

  /** Writes one line in a style (when colors are on), made safe. */
  public void line(Style style, String text) {
    print(style(style, text));
  }

  /** Writes an empty line on standard output. */
  public void line() {
    print("");
  }

  /**
   * Writes text that spans lines, such as a report, keeping its line breaks; every line is made
   * safe on its own.
   */
  public void block(String text) {
    if (text == null) {
      return;
    }
    text.lines().forEach(this::line);
  }

  /** Writes a label and a value aligned on a column, for key-value summaries. */
  public void field(String label, String value) {
    print(String.format("%-14s %s", safe(label) + ":", safe(value)));
  }

  /** Every line of standard output goes through here; {@code text} is already safe. */
  private void print(String text) {
    out.println(text);
    out.flush();
  }

  /** Wraps text in a style when colors are on; the text is made safe first. */
  public String style(Style style, String text) {
    String safeText = safe(text);
    return color ? style.sequence + safeText + RESET : safeText;
  }

  /**
   * Writes a table with a header row. Cell values are made safe; columns are as wide as their
   * widest value.
   */
  public void table(List<String> headers, List<List<String>> rows) {
    List<List<String>> all = new ArrayList<>();
    all.add(headers.stream().map(Output::safe).toList());
    for (List<String> row : rows) {
      all.add(row.stream().map(Output::safe).toList());
    }
    int[] widths = new int[headers.size()];
    for (List<String> row : all) {
      for (int i = 0; i < row.size(); i++) {
        widths[i] = Math.max(widths[i], row.get(i).length());
      }
    }
    for (int r = 0; r < all.size(); r++) {
      List<String> row = all.get(r);
      StringBuilder text = new StringBuilder();
      for (int i = 0; i < row.size(); i++) {
        boolean last = i == row.size() - 1;
        String cell = last ? row.get(i) : String.format("%-" + widths[i] + "s  ", row.get(i));
        text.append(r == 0 ? style(Style.BOLD, cell) : cell);
      }
      print(text.toString().stripTrailing());
    }
  }

  /**
   * A status line for people on standard error, such as progress or "Cancelling...": standard
   * output stays for the result, and JSON output keeps standard error for errors only.
   */
  public void notice(String message) {
    if (!json) {
      err.println(style(Style.FAINT, message));
      err.flush();
    }
  }

  /** A warning for people; JSON output keeps standard error for errors only. */
  public void warn(String message) {
    if (!json) {
      err.println(style(Style.YELLOW, "warning: ") + safe(message));
      err.flush();
    }
  }

  /**
   * Reports a failed command on standard error.
   *
   * @param code stable machine-readable code (API Problem vocabulary)
   * @param hint what the user can do, or null
   */
  public void error(String code, String message, String hint, int exitCode) {
    if (json) {
      Map<String, Object> error = new LinkedHashMap<>();
      error.put("code", code);
      error.put("message", message);
      error.put("hint", hint);
      error.put("exitCode", exitCode);
      err.println(JSON.writeValueAsString(Map.of("error", error)));
    } else {
      err.println(style(Style.RED, "error: ") + safe(message));
      if (hint != null) {
        err.println("hint: " + safe(hint));
      }
    }
    err.flush();
  }

  /** The error stream, for stack traces requested with {@code --debug}. */
  public PrintWriter errorStream() {
    return err;
  }

  /**
   * Replaces control characters, which could carry terminal escape sequences, with U+FFFD. Tabs
   * become spaces so tables stay aligned.
   */
  public static String safe(String text) {
    if (text == null) {
      return "";
    }
    StringBuilder safe = new StringBuilder(text.length());
    text.codePoints()
        .forEach(cp -> {
          if (cp == '\t') {
            safe.append(' ');
          } else if (Character.isISOControl(cp)
              || Character.getType(cp) == Character.FORMAT && cp != 0x200D) {
            safe.append('\uFFFD');
          } else {
            safe.appendCodePoint(cp);
          }
        });
    return safe.toString();
  }
}
