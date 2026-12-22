package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.documents.LineDiff;
import java.util.ArrayList;
import java.util.List;

/**
 * The difference between two versions of a file in the unified format of {@code diff -u}, without
 * its two header lines: any tool that shows diffs reads it, and so does a person.
 *
 * <p>The user approves what this shows, so it hides nothing: a missing newline at the end of the
 * file is marked as Git does, and in a file that mixes line endings a carriage return is shown as
 * {@code ␍}.
 *
 * @param text empty when nothing changed
 */
public record UnifiedDiff(String text, int added, int removed) {

  private static final int CONTEXT = 3;
  private static final String NO_NEWLINE = "\\ No newline at end of file";

  /** A line of the diff and whether the marker of a missing final newline follows it. */
  private record Row(LineDiff.Kind kind, String text, int oldLine, int newLine, boolean unended) {}

  /**
   * @param before null for a new file
   * @param after null for a deletion
   */
  public static UnifiedDiff of(String before, String after) {
    String a = before == null ? "" : before;
    String b = after == null ? "" : after;
    if (LineEndings.of(a) == LineEndings.MIXED || LineEndings.of(b) == LineEndings.MIXED) {
      a = a.replace("\r\n", "␍\n");
      b = b.replace("\r\n", "␍\n");
    } else if (LineEndings.of(a) != LineEndings.of(b) && !a.isEmpty() && !b.isEmpty()) {
      a = a.replace("\r\n", "␍\n");
      b = b.replace("\r\n", "␍\n");
    }
    List<Row> rows = rows(a, b);
    int added = 0;
    int removed = 0;
    for (Row row : rows) {
      added += row.kind() == LineDiff.Kind.ADDED ? 1 : 0;
      removed += row.kind() == LineDiff.Kind.REMOVED ? 1 : 0;
    }
    return new UnifiedDiff(hunks(rows), added, removed);
  }

  private static List<Row> rows(String a, String b) {
    boolean oldEnds = a.isEmpty() || a.endsWith("\n");
    boolean newEnds = b.isEmpty() || b.endsWith("\n");
    List<LineDiff.Line> lines = LineDiff.of(a, b);
    int lastOld = lines.stream().mapToInt(LineDiff.Line::oldLine).max().orElse(0);
    int lastNew = lines.stream().mapToInt(LineDiff.Line::newLine).max().orElse(0);
    List<Row> rows = new ArrayList<>();
    for (LineDiff.Line line : lines) {
      boolean oldUnended = !oldEnds && line.oldLine() == lastOld;
      boolean newUnended = !newEnds && line.newLine() == lastNew;
      if (line.kind() == LineDiff.Kind.SAME && oldUnended != newUnended) {
        // The same words, but one side has a final newline and the other does not.
        rows.add(new Row(LineDiff.Kind.REMOVED, line.text(), line.oldLine(), 0, oldUnended));
        rows.add(new Row(LineDiff.Kind.ADDED, line.text(), 0, line.newLine(), newUnended));
      } else {
        boolean unended =
            switch (line.kind()) {
              case SAME, REMOVED -> oldUnended;
              case ADDED -> newUnended;
            };
        rows.add(new Row(line.kind(), line.text(), line.oldLine(), line.newLine(), unended));
      }
    }
    return rows;
  }

  private static String hunks(List<Row> rows) {
    StringBuilder out = new StringBuilder();
    int oldLine = 0; // last line of each side already passed
    int newLine = 0;
    int i = 0;
    while (i < rows.size()) {
      int change = i;
      while (change < rows.size() && rows.get(change).kind() == LineDiff.Kind.SAME) {
        change++;
      }
      if (change == rows.size()) {
        break;
      }
      int start = Math.max(i, change - CONTEXT);
      oldLine += start - i; // the rows skipped are the same on both sides
      newLine += start - i;
      int end = endOfHunk(rows, change);
      int olds = 0;
      int news = 0;
      StringBuilder body = new StringBuilder();
      for (Row row : rows.subList(start, end)) {
        olds += row.kind() == LineDiff.Kind.ADDED ? 0 : 1;
        news += row.kind() == LineDiff.Kind.REMOVED ? 0 : 1;
        body.append(
                switch (row.kind()) {
                  case SAME -> ' ';
                  case ADDED -> '+';
                  case REMOVED -> '-';
                })
            .append(row.text())
            .append('\n');
        if (row.unended()) {
          body.append(NO_NEWLINE).append('\n');
        }
      }
      out.append("@@ -").append(range(oldLine, olds));
      out.append(" +").append(range(newLine, news)).append(" @@\n").append(body);
      oldLine += olds;
      newLine += news;
      i = end;
    }
    return out.toString();
  }

  /** Changes with at most twice the context between them share a hunk. */
  private static int endOfHunk(List<Row> rows, int change) {
    int last = change;
    for (int i = change; i < rows.size() && i - last <= 2 * CONTEXT; i++) {
      if (rows.get(i).kind() != LineDiff.Kind.SAME) {
        last = i;
      }
    }
    return Math.min(rows.size(), last + 1 + CONTEXT);
  }

  /** {@code start,count}; an empty range names the line before it, as diff does. */
  private static String range(int passed, int count) {
    return (count == 0 ? passed : passed + 1) + "," + count;
  }
}
