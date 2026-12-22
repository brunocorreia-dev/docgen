package io.github.brunocorreiadev.docgen.backend.executions;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** What the user approves is this text, so it must say everything the write will do (T-50). */
class UnifiedDiffTest {

  private static final Pattern HUNK = Pattern.compile("@@ -(\\d+),(\\d+) \\+(\\d+),(\\d+) @@");

  @Test
  void showsAChangeWithItsContextAndTwoFarApartInTwoHunks() {
    String before = "1\n2\n3\n4\n5\n6\n7\n8\n9\n10\n11\n12\n13\n14\n";
    String after = before.replace("2\n3", "2\nnew\n3").replace("13\n", "");

    UnifiedDiff diff = UnifiedDiff.of(before, after);

    assertThat(diff.text())
        .isEqualTo(
            """
            @@ -1,5 +1,6 @@
             1
             2
            +new
             3
             4
             5
            @@ -10,5 +11,4 @@
             10
             11
             12
            -13
             14
            """);
    assertThat(diff.added()).isEqualTo(1);
    assertThat(diff.removed()).isEqualTo(1);
  }

  @Test
  void aNewAndADeletedFileAreShownWhole() {
    assertThat(UnifiedDiff.of(null, "a\nb\n").text()).isEqualTo("@@ -0,0 +1,2 @@\n+a\n+b\n");
    assertThat(UnifiedDiff.of("a\nb\n", null).text()).isEqualTo("@@ -1,2 +0,0 @@\n-a\n-b\n");
    assertThat(UnifiedDiff.of(null, "")).isEqualTo(new UnifiedDiff("", 0, 0));
  }

  @Test
  void aChangeThatOnlyTouchesLineEndingsIsVisible() {
    assertThat(UnifiedDiff.of("a\nb", "a\nb\n").text())
        .isEqualTo("@@ -1,2 +1,2 @@\n a\n-b\n\\ No newline at end of file\n+b\n");
    assertThat(UnifiedDiff.of("a\nb\n", "a\nb").text())
        .isEqualTo("@@ -1,2 +1,2 @@\n a\n-b\n+b\n\\ No newline at end of file\n");
    assertThat(UnifiedDiff.of("a\r\nb\n", "a\nb\n").text())
        .isEqualTo("@@ -1,2 +1,2 @@\n-a␍\n+a\n b\n");
    // A file that is CRLF throughout and stays so is shown without noise.
    assertThat(UnifiedDiff.of("a\r\nb\r\n", "a\r\nc\r\n").text())
        .isEqualTo("@@ -1,2 +1,2 @@\n a\n-b\n+c\n");
  }

  /** The strongest check: the diff alone turns the old text into the new one. */
  @Test
  void applyingTheDiffGivesTheNewText() {
    Random random = new Random(42);
    for (int round = 0; round < 500; round++) {
      String before = text(random);
      String after = text(random);
      UnifiedDiff diff = UnifiedDiff.of(before, after);
      assertThat(patch(before, diff.text())).as(diff.text()).isEqualTo(after);
    }
  }

  private static String text(Random random) {
    StringBuilder text = new StringBuilder();
    int lines = random.nextInt(30);
    for (int i = 0; i < lines; i++) {
      text.append((char) ('a' + random.nextInt(4))).append('\n');
    }
    if (lines > 0 && random.nextBoolean()) {
      text.setLength(text.length() - 1);
    }
    return text.toString();
  }

  private static String patch(String before, String diff) {
    List<String> old = pieces(before);
    List<String> out = new ArrayList<>();
    int read = 0;
    String[] lines = diff.split("\n");
    for (int i = 0; i < lines.length; i++) {
      Matcher hunk = HUNK.matcher(lines[i]);
      if (hunk.matches()) {
        int start = Integer.parseInt(hunk.group(1)) - (hunk.group(2).equals("0") ? 0 : 1);
        while (read < start) {
          out.add(old.get(read++));
        }
        assertThat(Integer.parseInt(hunk.group(3)) - (hunk.group(4).equals("0") ? 0 : 1))
            .isEqualTo(out.size());
        continue;
      }
      if (lines[i].isEmpty()) {
        continue;
      }
      boolean unended = i + 1 < lines.length && lines[i + 1].startsWith("\\");
      String piece = lines[i].substring(1) + (unended ? "" : "\n");
      switch (lines[i].charAt(0)) {
        case ' ' -> {
          assertThat(old.get(read++)).isEqualTo(piece);
          out.add(piece);
        }
        case '-' -> assertThat(old.get(read++)).isEqualTo(piece);
        case '+' -> out.add(piece);
        default -> assertThat(lines[i]).startsWith("\\ No newline");
      }
    }
    while (read < old.size()) {
      out.add(old.get(read++));
    }
    return String.join("", out);
  }

  /** The lines of a text, each with its line break. */
  private static List<String> pieces(String text) {
    List<String> pieces = new ArrayList<>();
    int from = 0;
    while (from < text.length()) {
      int end = text.indexOf('\n', from);
      int to = end < 0 ? text.length() : end + 1;
      pieces.add(text.substring(from, to));
      from = to;
    }
    return pieces;
  }
}
