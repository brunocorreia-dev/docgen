package io.github.brunocorreiadev.docgen.cli.output;

import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Builds a Markdown document in which texts stay texts.
 *
 * <p>Names of files and projects, and what a model wrote, go into the files that commands export.
 * They are escaped, so that none of them becomes a link, a tag, a heading or one more column of a
 * table in whatever shows the file. What looks like a password or a key is left out of them: a file
 * ends up with other people.
 */
public final class Markdown {

  /** What means something inside a line; an underscore between letters does not. */
  private static final Pattern INLINE =
      Pattern.compile("[\\\\`*<>\\[\\]|~]|&(?=[#\\w])|(?<![\\p{L}\\p{N}])_|_(?![\\p{L}\\p{N}])");

  /** What means something only at the start of a line: a heading, a list, a rule, a setext line. */
  private static final Pattern LINE_START = Pattern.compile("^(?:[#+=-]|(\\d{1,9})(?=[.)]))");

  private final StringBuilder document = new StringBuilder();

  /** The text as one line that shows as it is. */
  public static String escape(String text) {
    String line = Output.safe(SecretRedactor.redact(text == null ? "" : text).text()).strip();
    return INLINE.matcher(line).replaceAll(found -> "\\\\" + quoted(found.group()));
  }

  private static String quoted(String character) {
    return character.equals("\\") ? "\\\\" : character;
  }

  private static String escapeLine(String text) {
    return LINE_START
        .matcher(escape(text))
        .replaceFirst(
            found -> found.group(1) == null ? "\\\\" + found.group() : found.group(1) + "\\\\");
  }

  public Markdown heading(int level, String text) {
    return block("#".repeat(level) + " " + escape(text));
  }

  public Markdown paragraph(String text) {
    return block(escapeLine(text));
  }

  /** A text of more than one line, such as a request, marked as the words of someone else. */
  public Markdown quote(String text) {
    // Before the lines are taken apart: a key is recognised by its first and its last line.
    return block(
        SecretRedactor.redact(text)
            .text()
            .strip()
            .lines()
            .map(line -> ("> " + escapeLine(line)).stripTrailing())
            .collect(Collectors.joining("\n")));
  }

  public Markdown bullets(List<String> items) {
    return block(String.join("\n", items.stream().map(item -> "- " + escapeLine(item)).toList()));
  }

  public Markdown table(List<String> headers, List<List<String>> rows) {
    StringBuilder table = new StringBuilder(row(headers)).append('\n');
    table.append("|").append("---|".repeat(headers.size()));
    rows.forEach(cells -> table.append('\n').append(row(cells)));
    return block(table.toString());
  }

  private static String row(List<String> cells) {
    return "| " + String.join(" | ", cells.stream().map(Markdown::escape).toList()) + " |";
  }

  private Markdown block(String text) {
    if (!text.isEmpty()) {
      document.append(document.isEmpty() ? "" : "\n").append(text).append('\n');
    }
    return this;
  }

  @Override
  public String toString() {
    return document.toString();
  }
}
