package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Cuts a file into chunks small enough to be worth sending alone (B6-T4). Markdown is cut at its
 * headings. Anything else is cut where a new part seems to start: at a line after a blank one, the
 * less indented the better, which in most languages is between two declarations. No language is
 * parsed, so a file DocGen has never seen is cut sensibly too.
 *
 * <p>It works on text the guardian already redacted: a secret cannot survive by sitting on a cut.
 */
final class Chunker {

  /** Most lines and characters in a chunk; a longer line is cut. About 1 000 tokens. */
  static final int MAX_LINES = 80;

  static final int MAX_CHARS = 4_000;

  /** The size a chunk tries to have, and the least it has when there is more text. */
  private static final int TARGET_LINES = 40;

  private static final int MIN_LINES = 8;

  private static final int MAX_LABEL = 120;

  /** How far a line is looked at to find its indentation or its first words. */
  private static final int MAX_INDENT = 200;

  private static final Set<String> DECLARATIONS =
      Set.of(
          "class",
          "interface",
          "enum",
          "record",
          "struct",
          "trait",
          "impl",
          "module",
          "namespace",
          "def",
          "function",
          "func",
          "fn",
          "fun",
          "type",
          "object",
          "table",
          "@interface");

  private static final Set<String> STATEMENTS =
      Set.of(
          "if",
          "else",
          "for",
          "while",
          "do",
          "switch",
          "case",
          "try",
          "catch",
          "finally",
          "with",
          "return",
          "throw",
          "synchronized",
          "elif",
          "except",
          "when",
          "match",
          "new",
          "await");

  private Chunker() {}

  /**
   * @param startLine first line, counted from 1
   * @param endLine last line, included
   * @param label the section's heading or the first declaration in the chunk, or null
   */
  record Chunk(int startLine, int endLine, String label, String text) {}

  static List<Chunk> chunk(String path, String content) {
    String text = content.replace("\r\n", "\n");
    // A final line break ends the last line; it does not start another.
    String[] lines =
        (text.endsWith("\n") ? text.substring(0, text.length() - 1) : text).split("\n", -1);
    return "Markdown".equals(Languages.of(path)) ? sections(lines) : parts(lines);
  }

  private static List<Chunk> parts(String[] lines) {
    List<Chunk> chunks = new ArrayList<>();
    int start = 0;
    while (start < lines.length) {
      int limit = limit(lines, start);
      int end = limit < lines.length ? cut(lines, start, limit) : limit;
      add(chunks, lines, start, end, null);
      start = end;
    }
    return chunks;
  }

  /** Markdown: one chunk per section, with short sections kept together. */
  private static List<Chunk> sections(String[] lines) {
    List<Chunk> chunks = new ArrayList<>();
    boolean fenced = false;
    String heading = null;
    int start = 0;
    while (start < lines.length) {
      int end = limit(lines, start);
      // A long section goes on in the next chunk under the same heading.
      String label = heading;
      boolean empty = true;
      for (int i = start; i < end; i++) {
        if (!fenced && isHeading(lines[i])) {
          if (i - start >= MIN_LINES) {
            end = i;
            break;
          }
          heading = label(lines[i].substring(lines[i].indexOf(' ')));
          label = empty ? heading : label;
        }
        if (lines[i].stripLeading().startsWith("```")) {
          fenced = !fenced;
        }
        empty &= lines[i].isBlank();
      }
      add(chunks, lines, start, end, label);
      start = end;
    }
    return chunks;
  }

  /** The line after the last one that fits, at least one after {@code start}. */
  private static int limit(String[] lines, int start) {
    int chars = 0;
    int i = start;
    // A few lines more are better than a last chunk with only the closing braces.
    int most = lines.length - start <= MAX_LINES + MIN_LINES ? lines.length : start + MAX_LINES;
    while (i < most) {
      chars += lines[i].length() + 1;
      if (chars > MAX_CHARS && i > start) {
        break;
      }
      i++;
    }
    return i;
  }

  /** Where to end the chunk: the least indented start of a part, near the target size. */
  private static int cut(String[] lines, int start, int limit) {
    int best = limit;
    int bestIndent = Integer.MAX_VALUE;
    int bestDistance = Integer.MAX_VALUE;
    for (int i = start + MIN_LINES; i < limit; i++) {
      if (lines[i].isBlank() || !lines[i - 1].isBlank()) {
        continue;
      }
      int indent = indent(lines[i]);
      int distance = Math.abs(i - start - TARGET_LINES);
      if (indent < bestIndent || (indent == bestIndent && distance < bestDistance)) {
        best = i;
        bestIndent = indent;
        bestDistance = distance;
      }
    }
    return best;
  }

  private static int indent(String line) {
    int width = 0;
    for (int i = 0; i < line.length() && width < MAX_INDENT; i++) {
      char c = line.charAt(i);
      if (c == '\t') {
        width += 4;
      } else if (c == ' ') {
        width++;
      } else {
        break;
      }
    }
    return width;
  }

  /**
   * @param heading the section's, or null to look for a declaration
   */
  private static void add(List<Chunk> chunks, String[] lines, int start, int end, String heading) {
    // Blank lines around a chunk say nothing; a chunk of only blank lines does not exist.
    int first = start;
    int last = end;
    while (first < last && lines[first].isBlank()) {
      first++;
    }
    while (last > first && lines[last - 1].isBlank()) {
      last--;
    }
    if (first == last) {
      return;
    }
    StringBuilder text = new StringBuilder();
    for (int i = first; i < last; i++) {
      text.append(i > first ? "\n" : "").append(lines[i]);
    }
    if (text.length() > MAX_CHARS) {
      int cut = Character.isHighSurrogate(text.charAt(MAX_CHARS - 1)) ? MAX_CHARS - 1 : MAX_CHARS;
      text.setLength(cut);
    }
    chunks.add(
        new Chunk(
            first + 1,
            last,
            heading != null ? heading : declaration(lines, first, last),
            text.toString()));
  }

  private static boolean isHeading(String line) {
    int level = 0;
    while (level < line.length() && level < 7 && line.charAt(level) == '#') {
      level++;
    }
    return level >= 1 && level <= 6 && level < line.length() && line.charAt(level) == ' ';
  }

  /** The first line that looks like a declaration, as a label for the reader; a guess. */
  private static String declaration(String[] lines, int from, int to) {
    for (int i = from; i < to; i++) {
      String line = lines[i].length() > 400 ? lines[i].substring(0, 400) : lines[i];
      line = line.strip();
      if (line.isEmpty()
          || line.startsWith("*")
          || line.startsWith("/")
          || line.startsWith("#")
          || line.startsWith("@")
          || line.startsWith("--")
          || line.startsWith("import ")
          || line.startsWith("package ")) {
        continue;
      }
      String[] words = line.split("[\\s(<:{]+", 8);
      if (words.length == 0 || STATEMENTS.contains(words[0])) {
        continue;
      }
      for (int w = 0; w < words.length - 1; w++) {
        if (DECLARATIONS.contains(words[w].toLowerCase(Locale.ROOT))) {
          return label(line);
        }
      }
      boolean opens = line.endsWith("{") || line.endsWith("(");
      // "void run() {" and "private Result find(" declare; "expect(" and "list.forEach(" call.
      int parenthesis = line.indexOf('(');
      boolean declares = parenthesis > 0 && line.substring(0, parenthesis).strip().contains(" ");
      if (opens && declares && line.indexOf('=') < 0 && line.indexOf('.') < 0) {
        return label(line);
      }
    }
    return null;
  }

  private static String label(String line) {
    String clean = ModuleMapper.clean(line);
    if (clean.endsWith("{") || clean.endsWith("(")) {
      clean = clean.substring(0, clean.length() - 1).strip();
    }
    if (clean.length() > MAX_LABEL) {
      int cut = Character.isHighSurrogate(clean.charAt(MAX_LABEL - 1)) ? MAX_LABEL - 1 : MAX_LABEL;
      clean = clean.substring(0, cut);
    }
    return clean.isEmpty() ? null : clean;
  }
}
