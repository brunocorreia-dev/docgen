package io.github.brunocorreiadev.docgen.backend.memory;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The YAML frontmatter of a note, read and written with a deliberately small parser (D-45 item 3):
 * only top-level {@code key: value} lines with a plain or quoted scalar are understood. Every other
 * line (lists, nested maps, comments) is kept verbatim and written back, so the user's Obsidian
 * properties, such as {@code tags}, survive a rewrite by DocGen. A YAML library was not added:
 * DocGen needs eight scalar keys, and a full parser of untrusted files is more attack surface than
 * that is worth.
 *
 * <p>A file is a DocGen note only when its frontmatter says {@code docgen_managed: true} and every
 * key DocGen writes is valid ({@link #managed()}); otherwise it is the user's note, indexed but
 * never rewritten.
 */
final class Frontmatter {

  /** The keys DocGen writes, in the order it writes them (ADR 0016, plus the note's title). */
  static final List<String> KEYS =
      List.of(
          "docgen_id",
          "title",
          "category",
          "project",
          "source",
          "created",
          "updated",
          "docgen_hash",
          "docgen_managed");

  private static final Set<String> OWN = Set.copyOf(KEYS);
  private static final Pattern SCALAR =
      Pattern.compile("([A-Za-z_][A-Za-z0-9_-]*):(?:[ \\t]+(.*))?");
  private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

  private final Map<String, String> values;
  private final List<String> lines;
  private final String body;

  private Frontmatter(Map<String, String> values, List<String> lines, String body) {
    this.values = values;
    this.lines = lines;
    this.body = body;
  }

  /** The facts of a managed note, as its frontmatter states them. */
  record Managed(
      UUID id,
      String title,
      MemoryCategory category,
      UUID projectId,
      NoteOrigin origin,
      UUID taskId,
      Instant created,
      Instant updated,
      String writtenHash) {}

  /**
   * Splits a file into its frontmatter and body. Line breaks are normalized first; a byte order
   * mark is dropped. A file without a complete frontmatter block is all body.
   */
  static Frontmatter parse(String text) {
    String content = NoteText.lineBreaks(text.startsWith("\uFEFF") ? text.substring(1) : text);
    if (!content.startsWith("---\n")) {
      return new Frontmatter(Map.of(), List.of(), content);
    }
    int end = -1;
    int lineStart = 4;
    while (lineStart <= content.length()) {
      int lineEnd = content.indexOf('\n', lineStart);
      String line = content.substring(lineStart, lineEnd < 0 ? content.length() : lineEnd);
      if (line.equals("---") || line.equals("...")) {
        end = lineStart;
        break;
      }
      if (lineEnd < 0) {
        break;
      }
      lineStart = lineEnd + 1;
    }
    if (end < 0) {
      return new Frontmatter(Map.of(), List.of(), content);
    }
    Map<String, String> values = new LinkedHashMap<>();
    List<String> lines = new ArrayList<>();
    String block = content.substring(4, end);
    for (String line : block.isEmpty() ? new String[0] : block.split("\n", -1)) {
      if (line.isEmpty() && lines.isEmpty() && values.isEmpty()) {
        continue;
      }
      lines.add(line);
      Matcher m = SCALAR.matcher(line);
      if (m.matches()) {
        String value = unquote(m.group(2) == null ? "" : m.group(2).strip());
        // The first occurrence wins, as in most YAML readers that tolerate duplicates.
        values.putIfAbsent(m.group(1), value);
      }
    }
    int bodyStart = content.indexOf('\n', end);
    String body = bodyStart < 0 ? "" : content.substring(bodyStart + 1);
    return new Frontmatter(values, List.copyOf(lines), body);
  }

  /** The text after the frontmatter. */
  String body() {
    return body;
  }

  /** A top-level scalar value, unquoted; null when absent or not a scalar. */
  String value(String key) {
    return values.get(key);
  }

  /** The managed note's facts, or null when the file is not a valid DocGen note. */
  Managed managed() {
    if (!"true".equals(values.get("docgen_managed"))) {
      return null;
    }
    try {
      UUID id = uuid(values.get("docgen_id"));
      String title = values.get("title");
      MemoryCategory category = MemoryCategory.valueOf(values.get("category"));
      String project = values.get("project");
      UUID projectId = project == null || project.isEmpty() ? null : uuid(project);
      Source source = Source.parse(values.get("source"));
      Instant created = Instant.parse(values.get("created"));
      Instant updated = Instant.parse(values.get("updated"));
      String hash = values.get("docgen_hash");
      String shown = title == null ? "" : NoteText.shown(title);
      if (id == null
          || shown.isEmpty()
          || source == null
          || hash == null
          || !HASH.matcher(hash).matches()) {
        return null;
      }
      return new Managed(
          id, shown, category, projectId, source.origin(), source.taskId(), created, updated, hash);
    } catch (IllegalArgumentException | NullPointerException | DateTimeParseException e) {
      return null;
    }
  }

  /**
   * The whole file for a managed note: DocGen's keys first, then the lines of the previous
   * frontmatter that are not DocGen's, in their order, then the body.
   */
  static String render(NoteDocument document, String writtenHash, List<String> preserved) {
    StringBuilder out = new StringBuilder("---\n");
    NoteContent content = document.content();
    out.append("docgen_id: ").append(document.id()).append('\n');
    out.append("title: ").append(quote(content.title())).append('\n');
    out.append("category: ").append(content.category().name()).append('\n');
    if (content.projectId() != null) {
      out.append("project: ").append(content.projectId()).append('\n');
    }
    out.append("source: ")
        .append(new Source(document.origin(), document.taskId()).render())
        .append('\n');
    out.append("created: ").append(document.created()).append('\n');
    out.append("updated: ").append(document.updated()).append('\n');
    out.append("docgen_hash: ").append(writtenHash).append('\n');
    out.append("docgen_managed: true\n");
    for (String line : preserved) {
      out.append(line).append('\n');
    }
    out.append("---\n");
    return out.append(content.body()).toString();
  }

  /**
   * The lines of this frontmatter that DocGen does not own: everything but its keys and the
   * indented or list lines that follow one of them (a value the user turned into a list).
   */
  List<String> preservedLines() {
    List<String> kept = new ArrayList<>();
    boolean skipping = false;
    for (String line : lines) {
      Matcher m = SCALAR.matcher(line);
      if (m.matches()) {
        skipping = OWN.contains(m.group(1));
      } else if (!(line.startsWith(" ") || line.startsWith("\t") || line.startsWith("- "))) {
        skipping = false;
      }
      if (!skipping) {
        kept.add(line);
      }
    }
    // Trailing blank lines would pile up on each rewrite.
    while (!kept.isEmpty() && kept.getLast().isBlank()) {
      kept.removeLast();
    }
    return Collections.unmodifiableList(kept);
  }

  /** Who wrote a note: {@code user}, {@code agent}, {@code task:<id>} or {@code task}. */
  private record Source(NoteOrigin origin, UUID taskId) {

    static Source parse(String value) {
      if (value == null) {
        return null;
      }
      return switch (value) {
        case "user" -> new Source(NoteOrigin.USER, null);
        case "agent" -> new Source(NoteOrigin.AGENT, null);
        // A task removed since: the note stays, its task link does not (task_id ON DELETE SET
        // NULL).
        case "task" -> new Source(NoteOrigin.TASK, null);
        default -> {
          if (value.startsWith("task:")) {
            UUID task = uuid(value.substring(5));
            yield task == null ? null : new Source(NoteOrigin.TASK, task);
          }
          yield null;
        }
      };
    }

    String render() {
      return switch (origin) {
        case USER -> "user";
        case AGENT -> "agent";
        case TASK -> taskId == null ? "task" : quote("task:" + taskId);
        case EXTERNAL -> throw new IllegalStateException("DocGen did not write this note");
      };
    }
  }

  private static UUID uuid(String value) {
    if (value == null) {
      return null;
    }
    try {
      UUID id = UUID.fromString(value);
      return id.toString().equals(value.toLowerCase(Locale.ROOT)) ? id : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** A double-quoted YAML scalar: backslash and quote escaped, nothing else to escape. */
  static String quote(String value) {
    return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }

  /**
   * The value of a scalar: a double-quoted one with {@code \"} and {@code \\} escapes, a
   * single-quoted one with {@code ''}, or a plain one with a trailing {@code # comment} removed.
   */
  static String unquote(String raw) {
    if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
      StringBuilder out = new StringBuilder();
      String inner = raw.substring(1, raw.length() - 1);
      for (int i = 0; i < inner.length(); i++) {
        char c = inner.charAt(i);
        if (c == '\\' && i + 1 < inner.length()) {
          char next = inner.charAt(++i);
          out.append(
              switch (next) {
                case 'n' -> '\n';
                case 't' -> '\t';
                default -> next;
              });
        } else {
          out.append(c);
        }
      }
      return out.toString();
    }
    if (raw.length() >= 2 && raw.startsWith("'") && raw.endsWith("'")) {
      return raw.substring(1, raw.length() - 1).replace("''", "'");
    }
    int comment = raw.indexOf(" #");
    return (comment < 0 ? raw : raw.substring(0, comment)).strip();
  }
}
