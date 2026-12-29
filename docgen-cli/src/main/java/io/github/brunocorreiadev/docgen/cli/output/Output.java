package io.github.brunocorreiadev.docgen.cli.output;

import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import tools.jackson.core.SerializableString;
import tools.jackson.core.io.CharacterEscapes;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * Writes what a command produces: results on standard output, messages on standard error.
 *
 * <p>Two formats. Text is for people: tables, short labels, colors when the terminal allows them.
 * JSON is for scripts: one document per command, with the same field names as the API schemas in
 * {@code docs/api/openapi.yaml}, so a script can move from the CLI to the API without remapping.
 *
 * <p>Repository content and file names are untrusted (threat model T-06): every value printed as
 * text goes through {@link #safe(String)}, so a file name with terminal escape sequences cannot
 * rewrite the screen. JSON escapes the same characters as {@code \}{@code uXXXX} instead: the raw
 * document is safe to print, and a parser still reads the exact value.
 */
public final class Output {

  private static final JsonMapper JSON =
      JsonMapper.builder(JsonFactory.builder().characterEscapes(new TerminalSafeEscapes()).build())
          .enable(SerializationFeature.INDENT_OUTPUT)
          .build();

  /**
   * The same documents in ASCII only, for an output that is not UTF-8 (a Linux process without a
   * locale, a Windows console code page). Text there loses what it cannot show, as any program's
   * does; a script reading JSON must get every character, so these go out as escapes.
   */
  private static final JsonMapper ASCII_JSON =
      JSON.rebuild().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build();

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
  private final JsonMapper mapper;

  public Output(PrintWriter out, PrintWriter err, boolean json, boolean color) {
    this(out, err, json, color, false);
  }

  /**
   * @param asciiJson whether JSON keeps to ASCII, because the streams cannot carry all of Unicode
   */
  public Output(PrintWriter out, PrintWriter err, boolean json, boolean color, boolean asciiJson) {
    this.out = Objects.requireNonNull(out, "out");
    this.err = Objects.requireNonNull(err, "err");
    this.json = json;
    this.color = color;
    this.mapper = asciiJson ? ASCII_JSON : JSON;
  }

  /** Whether the user asked for {@code --output json}. */
  public boolean json() {
    return json;
  }

  /**
   * The value as one JSON document, for a file in UTF-8. Same escaping as {@link #json(Object)}: a
   * file ends up in a terminal too. A file also ends up with other people, so its texts are {@link
   * #masked}.
   */
  public static String document(Object value) {
    return JSON.writeValueAsString(masked(value));
  }

  /** The value with everything in its texts that looks like a password or a key left out. */
  public static JsonNode masked(Object value) {
    return masked(JSON.<JsonNode>valueToTree(value));
  }

  private static JsonNode masked(JsonNode node) {
    switch (node) {
      case ObjectNode object ->
          object.propertyNames().forEach(name -> object.set(name, masked(object.get(name))));
      case ArrayNode array -> {
        for (int i = 0; i < array.size(); i++) {
          array.set(i, masked(array.get(i)));
        }
      }
      case StringNode text -> {
        return StringNode.valueOf(SecretRedactor.redact(text.stringValue()).text());
      }
      default -> {
        // A number or a boolean holds no secret.
      }
    }
    return node;
  }

  /** Writes the value as one JSON document on standard output. */
  public void json(Object value) {
    out.println(mapper.writeValueAsString(value));
    out.flush();
  }

  /**
   * Writes the value as one JSON document on a single line, for a command that keeps running after
   * it reports ({@code docgen serve}): a script reads the line while the process lives, without a
   * streaming parser. Same escaping as {@link #json(Object)}.
   */
  public void jsonLine(Object value) {
    out.println(
        mapper.writer().without(SerializationFeature.INDENT_OUTPUT).writeValueAsString(value));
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

  /**
   * Writes a unified diff, one color per kind of line. Unlike {@link #line(String)} it keeps the
   * tabs: the user approves what is shown, and a tab turned into a space is a different file. A tab
   * only moves the cursor forward, so it is safe.
   */
  public void diff(String text) {
    // Not lines(): a carriage return alone must not look like the start of another line.
    for (String line : text.split("\n")) {
      String safe =
          Arrays.stream(line.split("\t", -1)).map(Output::safe).collect(Collectors.joining("\t"));
      Style style =
          switch (line.isEmpty() ? ' ' : line.charAt(0)) {
            case '+' -> Style.GREEN;
            case '-' -> Style.RED;
            case '@', '\\' -> Style.FAINT;
            default -> null;
          };
      print(style == null || !color ? safe : style.sequence + safe + RESET);
    }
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
      err.println(mapper.writeValueAsString(Map.of("error", error)));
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
          } else if (unsafe(cp)) {
            safe.append('\uFFFD');
          } else {
            safe.appendCodePoint(cp);
          }
        });
    return safe.toString();
  }

  /**
   * Whether a character must not reach a terminal as it is: C0 and C1 control characters (ESC and
   * CSI start escape sequences) and format characters such as the bidirectional overrides, which
   * make a name display differently from what it is. The zero-width joiner stays: emoji need it.
   */
  static boolean unsafe(int codePoint) {
    return Character.isISOControl(codePoint)
        || Character.getType(codePoint) == Character.FORMAT && codePoint != 0x200D;
  }

  /**
   * JSON escapes for the characters {@link #unsafe(int)} rejects. The serializer already escapes
   * the C0 controls; this adds DEL, the C1 controls and the format characters of the Basic
   * Multilingual Plane. Jackson asks about each UTF-16 unit, so the few format characters outside
   * it (the invisible tag characters) pass as they are; they move no cursor and run no sequence.
   */
  private static final class TerminalSafeEscapes extends CharacterEscapes {

    private static final long serialVersionUID = 1L;

    private final int[] ascii = standardAsciiEscapesForJSON();

    TerminalSafeEscapes() {
      ascii[0x7F] = ESCAPE_STANDARD;
    }

    @Override
    public int[] getEscapeCodesForAscii() {
      return ascii;
    }

    @Override
    public SerializableString getEscapeSequence(int ch) {
      return unsafe(ch) ? new SerializedString(String.format("\\u%04X", ch)) : null;
    }
  }
}
