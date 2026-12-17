package io.github.brunocorreiadev.docgen.desktop.markdown;

import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Block;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Code;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.CodeBlock;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Heading;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.ImagePlaceholder;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Inline;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.LineBreak;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Link;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.ListBlock;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Paragraph;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Quote;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Rule;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Table;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the Markdown DocGen generates and users write: headings, paragraphs, lists, quotes, code,
 * rules, pipe tables, emphasis, code spans, links and images. It is deliberately small and never
 * interprets HTML. Input is untrusted (it may come from a model): parsing is linear in its size,
 * nesting of quotes is bounded, and nothing is fetched.
 */
public final class MarkdownParser {

  /** Quotes nested deeper than this are shown as plain paragraphs. */
  static final int MAX_QUOTE_DEPTH = 8;

  /**
   * How far a code span or a link may reach for its closing mark: keeps text full of unmatched
   * brackets or backticks linear instead of quadratic.
   */
  static final int MAX_SPAN = 4096;

  /** Links nested in link labels deeper than this keep their label as plain text. */
  static final int MAX_INLINE_DEPTH = 8;

  /** Longest backtick run that opens a code span; longer runs are text. */
  private static final int MAX_TICKS = 16;

  private static final long SCAN_BUDGET_PER_CHAR = 32;

  private static final Pattern HEADING =
      Pattern.compile("^ {0,3}(#{1,6})(?:[ \\t]+(.*?))?[ \\t#]*$");
  private static final Pattern FENCE = Pattern.compile("^ {0,3}(`{3,}|~{3,})\\s*([^`\\s]*).*$");
  private static final Pattern RULE = Pattern.compile("^ {0,3}([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$");
  private static final Pattern BULLET = Pattern.compile("^ {0,3}[-*+][ \\t]+(.*)$");
  private static final Pattern ORDERED = Pattern.compile("^ {0,3}(\\d{1,9})[.)][ \\t]+(.*)$");
  private static final Pattern QUOTE = Pattern.compile("^ {0,3}> ?(.*)$");
  private static final Pattern TABLE_SEPARATOR =
      Pattern.compile("^\\s*\\|?\\s*:?-{1,}:?\\s*(\\|\\s*:?-{1,}:?\\s*)*\\|?\\s*$");

  private MarkdownParser() {}

  public static List<Block> parse(String markdown) {
    if (markdown == null || markdown.isEmpty()) {
      return List.of();
    }
    return blocks(markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1), 0);
  }

  private static List<Block> blocks(String[] lines, int depth) {
    List<Block> blocks = new ArrayList<>();
    int i = 0;
    while (i < lines.length) {
      String line = lines[i];
      if (line.isBlank()) {
        i++;
        continue;
      }
      Matcher fence = FENCE.matcher(line);
      if (fence.matches()) {
        String marker = fence.group(1);
        StringBuilder code = new StringBuilder();
        i++;
        while (i < lines.length && !lines[i].strip().startsWith(marker)) {
          code.append(lines[i]).append('\n');
          i++;
        }
        i++; // closing fence, or past the end
        blocks.add(new CodeBlock(fence.group(2), stripLastNewline(code)));
        continue;
      }
      if (line.startsWith("    ") || line.startsWith("\t")) {
        StringBuilder code = new StringBuilder();
        while (i < lines.length
            && (lines[i].startsWith("    ") || lines[i].startsWith("\t") || lines[i].isBlank())) {
          String content = lines[i].startsWith("\t") ? lines[i].substring(1) : lines[i];
          code.append(content.length() >= 4 ? content.substring(4) : content.strip()).append('\n');
          i++;
        }
        blocks.add(new CodeBlock("", stripLastNewline(code).stripTrailing()));
        continue;
      }
      Matcher heading = HEADING.matcher(line);
      if (heading.matches()) {
        String text = heading.group(2) == null ? "" : heading.group(2);
        blocks.add(new Heading(heading.group(1).length(), inlines(text)));
        i++;
        continue;
      }
      if (RULE.matcher(line).matches()) {
        blocks.add(new Rule());
        i++;
        continue;
      }
      Matcher quote = QUOTE.matcher(line);
      if (quote.matches()) {
        List<String> inner = new ArrayList<>();
        while (i < lines.length && !lines[i].isBlank()) {
          Matcher m = QUOTE.matcher(lines[i]);
          inner.add(m.matches() ? m.group(1) : lines[i]);
          i++;
        }
        if (depth >= MAX_QUOTE_DEPTH) {
          blocks.add(new Paragraph(inlines(String.join(" ", inner))));
        } else {
          blocks.add(new Quote(blocks(inner.toArray(String[]::new), depth + 1)));
        }
        continue;
      }
      Matcher bullet = BULLET.matcher(line);
      Matcher ordered = ORDERED.matcher(line);
      if (bullet.matches() || ordered.matches()) {
        boolean isOrdered = !bullet.matches();
        int start = isOrdered ? Integer.parseInt(ordered.group(1)) : 1;
        List<List<Inline>> items = new ArrayList<>();
        StringBuilder item = null;
        while (i < lines.length && !lines[i].isBlank()) {
          Matcher b = BULLET.matcher(lines[i]);
          Matcher o = ORDERED.matcher(lines[i]);
          boolean next = isOrdered ? o.matches() : b.matches();
          if (next) {
            if (item != null) {
              items.add(inlines(item.toString()));
            }
            item = new StringBuilder(isOrdered ? o.group(2) : b.group(1));
          } else if (item != null) {
            item.append(' ').append(lines[i].strip());
          }
          i++;
        }
        if (item != null) {
          items.add(inlines(item.toString()));
        }
        blocks.add(new ListBlock(isOrdered, start, items));
        continue;
      }
      if (line.contains("|")
          && i + 1 < lines.length
          && TABLE_SEPARATOR.matcher(lines[i + 1]).matches()) {
        List<List<Inline>> header = cells(line);
        i += 2;
        List<List<List<Inline>>> rows = new ArrayList<>();
        while (i < lines.length && !lines[i].isBlank() && lines[i].contains("|")) {
          rows.add(cells(lines[i]));
          i++;
        }
        blocks.add(new Table(header, rows));
        continue;
      }
      StringBuilder paragraph = new StringBuilder(line.strip());
      i++;
      while (i < lines.length && !lines[i].isBlank() && !startsBlock(lines[i])) {
        paragraph.append(lines[i].endsWith("  ") ? "\n" : " ");
        paragraph.append(lines[i].strip());
        i++;
      }
      blocks.add(new Paragraph(inlines(paragraph.toString())));
    }
    return List.copyOf(blocks);
  }

  private static boolean startsBlock(String line) {
    return HEADING.matcher(line).matches()
        || FENCE.matcher(line).matches()
        || QUOTE.matcher(line).matches()
        || BULLET.matcher(line).matches()
        || ORDERED.matcher(line).matches()
        || RULE.matcher(line).matches();
  }

  private static List<List<Inline>> cells(String row) {
    String trimmed = row.strip();
    if (trimmed.startsWith("|")) {
      trimmed = trimmed.substring(1);
    }
    if (trimmed.endsWith("|") && !trimmed.endsWith("\\|")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    List<List<Inline>> cells = new ArrayList<>();
    for (String cell : trimmed.split("(?<!\\\\)\\|", -1)) {
      cells.add(inlines(cell.strip().replace("\\|", "|")));
    }
    return cells;
  }

  /** Inline content: code spans, images, links, strong and emphasis; everything else is text. */
  static List<Inline> inlines(String text) {
    return inlines(text, new long[] {SCAN_BUDGET_PER_CHAR * text.length() + MAX_SPAN}, 0);
  }

  /**
   * {@code budget} bounds the characters looked at ahead of the cursor, so a line made of thousands
   * of unclosed brackets or backticks costs linear time: once spent, those marks are shown as text.
   * {@code depth} counts the link labels around {@code text}, so nested links cannot recurse
   * without bound on the UI thread.
   */
  private static List<Inline> inlines(String text, long[] budget, int depth) {
    List<Inline> out = new ArrayList<>();
    StringBuilder plain = new StringBuilder();
    boolean strong = false;
    boolean emphasis = false;
    int i = 0;
    while (i < text.length()) {
      char c = text.charAt(i);
      if (c == '\n') {
        flush(out, plain, strong, emphasis);
        out.add(new LineBreak());
        i++;
        continue;
      }
      if (c == '\\' && i + 1 < text.length() && isPunctuation(text.charAt(i + 1))) {
        plain.append(text.charAt(i + 1));
        i += 2;
        continue;
      }
      if (c == '`') {
        int ticks = run(text, i, '`');
        if (ticks > MAX_TICKS) {
          plain.append(text, i, i + ticks);
          i += ticks;
          continue;
        }
        int close = closingTicks(text, i + ticks, ticks, budget);
        if (close > 0) {
          flush(out, plain, strong, emphasis);
          out.add(new Code(text.substring(i + ticks, close).strip()));
          i = close + ticks;
          continue;
        }
      }
      if ((c == '!' && i + 1 < text.length() && text.charAt(i + 1) == '[') || c == '[') {
        int open = c == '!' ? i + 1 : i;
        int closeText = matching(text, open, '[', ']', budget);
        if (closeText > 0 && closeText + 1 < text.length() && text.charAt(closeText + 1) == '(') {
          int closeUrl = matching(text, closeText + 1, '(', ')', budget);
          if (closeUrl > 0) {
            String label = text.substring(open + 1, closeText);
            String destination = destination(text.substring(closeText + 2, closeUrl));
            flush(out, plain, strong, emphasis);
            out.add(
                c == '!'
                    ? new ImagePlaceholder(label, destination)
                    : new Link(
                        depth >= MAX_INLINE_DEPTH
                            ? label
                            : plainText(inlines(label, budget, depth + 1)),
                        destination));
            i = closeUrl + 1;
            continue;
          }
        }
      }
      if (c == '*' || c == '_') {
        int count = run(text, i, c);
        boolean intraword =
            c == '_'
                && i > 0
                && Character.isLetterOrDigit(text.charAt(i - 1))
                && i + count < text.length()
                && Character.isLetterOrDigit(text.charAt(i + count));
        if (!intraword) {
          flush(out, plain, strong, emphasis);
          if (count >= 2) {
            strong = !strong;
            count -= 2;
            i += 2;
          }
          if (count >= 1) {
            emphasis = !emphasis;
            i += 1;
          }
          continue;
        }
      }
      plain.append(c);
      i++;
    }
    flush(out, plain, strong, emphasis);
    return List.copyOf(out);
  }

  /** The text a reader sees, for labels of links and for tests. */
  public static String plainText(List<Inline> content) {
    StringBuilder text = new StringBuilder();
    for (Inline inline : content) {
      switch (inline) {
        case Text t -> text.append(t.text());
        case Code code -> text.append(code.text());
        case Link link -> text.append(link.text());
        case ImagePlaceholder image -> text.append(image.description());
        case LineBreak lineBreak -> text.append('\n');
      }
    }
    return text.toString();
  }

  private static void flush(
      List<Inline> out, StringBuilder plain, boolean strong, boolean emphasis) {
    if (!plain.isEmpty()) {
      out.add(new Text(plain.toString(), strong, emphasis));
      plain.setLength(0);
    }
  }

  private static int run(String text, int from, char c) {
    int end = from;
    while (end < text.length() && text.charAt(end) == c) {
      end++;
    }
    return end - from;
  }

  /** Start of a run of exactly {@code ticks} backticks after {@code from}, or -1. */
  private static int closingTicks(String text, int from, int ticks, long[] budget) {
    int end = Math.min(text.length(), from + MAX_SPAN);
    int i = from;
    while (i < end) {
      if (--budget[0] < 0) {
        return -1;
      }
      if (text.charAt(i) == '`') {
        int length = run(text, i, '`');
        if (length == ticks) {
          return i;
        }
        i += length;
      } else {
        i++;
      }
    }
    return -1;
  }

  /** Index of the bracket closing the one at {@code open}, or -1. */
  private static int matching(String text, int open, char opening, char closing, long[] budget) {
    int level = 0;
    int end = Math.min(text.length(), open + MAX_SPAN);
    for (int i = open; i < end; i++) {
      if (--budget[0] < 0) {
        return -1;
      }
      char c = text.charAt(i);
      if (c == '\\') {
        i++;
      } else if (c == opening) {
        level++;
      } else if (c == closing && --level == 0) {
        return i;
      }
    }
    return -1;
  }

  /** The address of a link, without an optional title; kept only to be shown. */
  private static String destination(String raw) {
    String value = raw.strip();
    if (value.startsWith("<") && value.contains(">")) {
      return value.substring(1, value.indexOf('>'));
    }
    int space = value.indexOf(' ');
    return space < 0 ? value : value.substring(0, space);
  }

  private static boolean isPunctuation(char c) {
    return "\\`*_{}[]()#+-.!|<>~\"'".indexOf(c) >= 0;
  }

  private static String stripLastNewline(StringBuilder text) {
    int length = text.length();
    return length > 0 && text.charAt(length - 1) == '\n'
        ? text.substring(0, length - 1)
        : text.toString();
  }
}
