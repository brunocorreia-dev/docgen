package io.github.brunocorreiadev.docgen.backend.documents;

import java.util.ArrayList;
import java.util.List;

/**
 * Line difference between two texts, shown before any write (EP07): the longest common subsequence
 * of lines, so the result is minimal. Texts too large for that are shown as a whole replacement.
 */
public final class LineDiff {

  /** Above this many line pairs the table would be too large; the diff becomes a replacement. */
  static final long MAX_CELLS = 16_000_000L;

  public enum Kind {
    SAME,
    ADDED,
    REMOVED
  }

  /**
   * One line of the difference.
   *
   * @param oldLine 1-based line in the old text, or 0 for an added line
   * @param newLine 1-based line in the new text, or 0 for a removed line
   */
  public record Line(Kind kind, String text, int oldLine, int newLine) {}

  private LineDiff() {}

  public static List<Line> of(String before, String after) {
    List<String> a = lines(before);
    List<String> b = lines(after);
    int prefix = 0;
    while (prefix < a.size() && prefix < b.size() && a.get(prefix).equals(b.get(prefix))) {
      prefix++;
    }
    int suffix = 0;
    while (suffix < a.size() - prefix
        && suffix < b.size() - prefix
        && a.get(a.size() - 1 - suffix).equals(b.get(b.size() - 1 - suffix))) {
      suffix++;
    }
    List<Line> out = new ArrayList<>();
    for (int i = 0; i < prefix; i++) {
      out.add(new Line(Kind.SAME, a.get(i), i + 1, i + 1));
    }
    middle(a.subList(prefix, a.size() - suffix), b.subList(prefix, b.size() - suffix), prefix, out);
    for (int i = suffix; i > 0; i--) {
      int oldIndex = a.size() - i;
      int newIndex = b.size() - i;
      out.add(new Line(Kind.SAME, a.get(oldIndex), oldIndex + 1, newIndex + 1));
    }
    return List.copyOf(out);
  }

  /** Whether the texts differ at all. */
  public static boolean changed(List<Line> diff) {
    return diff.stream().anyMatch(line -> line.kind() != Kind.SAME);
  }

  private static void middle(List<String> a, List<String> b, int offset, List<Line> out) {
    int n = a.size();
    int m = b.size();
    if ((long) (n + 1) * (m + 1) > MAX_CELLS) {
      for (int i = 0; i < n; i++) {
        out.add(new Line(Kind.REMOVED, a.get(i), offset + i + 1, 0));
      }
      for (int j = 0; j < m; j++) {
        out.add(new Line(Kind.ADDED, b.get(j), 0, offset + j + 1));
      }
      return;
    }
    int[][] lcs = new int[n + 1][m + 1];
    for (int i = n - 1; i >= 0; i--) {
      for (int j = m - 1; j >= 0; j--) {
        lcs[i][j] =
            a.get(i).equals(b.get(j))
                ? lcs[i + 1][j + 1] + 1
                : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
      }
    }
    int i = 0;
    int j = 0;
    while (i < n || j < m) {
      if (i < n && j < m && a.get(i).equals(b.get(j))) {
        out.add(new Line(Kind.SAME, a.get(i), offset + i + 1, offset + j + 1));
        i++;
        j++;
      } else if (i < n && (j == m || lcs[i + 1][j] >= lcs[i][j + 1])) {
        out.add(new Line(Kind.REMOVED, a.get(i), offset + i + 1, 0));
        i++;
      } else {
        out.add(new Line(Kind.ADDED, b.get(j), 0, offset + j + 1));
        j++;
      }
    }
  }

  /** Lines without their terminators; an empty text has no lines. */
  static List<String> lines(String text) {
    if (text == null || text.isEmpty()) {
      return List.of();
    }
    return text.lines().toList();
  }
}
