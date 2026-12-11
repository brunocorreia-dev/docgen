package io.github.brunocorreiadev.docgen.backend.documents;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.documents.LineDiff.Kind;
import io.github.brunocorreiadev.docgen.backend.documents.LineDiff.Line;
import java.util.List;
import org.junit.jupiter.api.Test;

class LineDiffTest {

  @Test
  void showsRemovedThenAddedLinesBetweenCommonOnes() {
    List<Line> diff = LineDiff.of("a\nb\nc\nd\n", "a\nx\nc\nd\ne\n");

    assertThat(diff)
        .containsExactly(
            new Line(Kind.SAME, "a", 1, 1),
            new Line(Kind.REMOVED, "b", 2, 0),
            new Line(Kind.ADDED, "x", 0, 2),
            new Line(Kind.SAME, "c", 3, 3),
            new Line(Kind.SAME, "d", 4, 4),
            new Line(Kind.ADDED, "e", 0, 5));
    assertThat(LineDiff.changed(diff)).isTrue();
  }

  @Test
  void fromNothingEverythingIsAdded() {
    assertThat(LineDiff.of("", "# T\n\ntext"))
        .extracting(Line::kind)
        .containsExactly(Kind.ADDED, Kind.ADDED, Kind.ADDED);
    assertThat(LineDiff.of(null, "")).isEmpty();
  }

  @Test
  void equalTextsHaveNoChange() {
    assertThat(LineDiff.changed(LineDiff.of("a\r\nb", "a\nb\n"))).isFalse();
  }

  @Test
  void findsTheLongestCommonPart() {
    List<Line> diff = LineDiff.of("x\na\nb\nc\ny", "z\na\nb\nc\nw");

    assertThat(diff.stream().filter(line -> line.kind() == Kind.SAME))
        .extracting(Line::text)
        .containsExactly("a", "b", "c");
  }

  @Test
  void hugeTextsBecomeAReplacement() {
    String before = "a\n".repeat(5000) + "x";
    String after = "b\n".repeat(5000) + "x";

    List<Line> diff = LineDiff.of(before, after);

    assertThat(diff).hasSize(10_001);
    assertThat(diff.getLast()).isEqualTo(new Line(Kind.SAME, "x", 5001, 5001));
  }
}
