package io.github.brunocorreiadev.docgen.desktop.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Code;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.ListBlock;
import io.github.brunocorreiadev.docgen.desktop.markdown.MarkdownParser;
import org.junit.jupiter.api.Test;

/** Hostile file names are shown as what they are (T-06). */
class SafeTextTest {

  @Test
  void ordinaryNamesAreKeptAsTheyAre() {
    String name = "src/Main.java";
    assertThat(SafeText.name(name)).isSameAs(name);
    assertThat(SafeText.name("docs/configuração/日本語 ファイル.md"))
        .isEqualTo("docs/configuração/日本語 ファイル.md");
    assertThat(SafeText.name(null)).isEmpty();
  }

  @Test
  void bidirectionalOverridesAndInvisibleCharactersAreShownAsEscapes() {
    assertThat(SafeText.name("invoice\u202Efdp.exe")).isEqualTo("invoice\\u202Efdp.exe");
    assertThat(SafeText.name("a\u2066b\u2069c\u200Bd\uFEFFe"))
        .isEqualTo("a\\u2066b\\u2069c\\u200Bd\\uFEFFe");
    assertThat(SafeText.name("tag\uDB40\uDC01")).isEqualTo("tag\\u{E0001}");
  }

  @Test
  void controlCharactersAndLineBreaksCannotSplitALine() {
    assertThat(SafeText.name("one\ntwo\rthree\tfour\u0007\u0085\u2028"))
        .isEqualTo("one\\u000Atwo\\u000Dthree\\u0009four\\u0007\\u0085\\u2028")
        .doesNotContain("\n", "\r");
    assertThat(SafeText.name("lone\uD800surrogate")).isEqualTo("lone\\uD800surrogate");
  }

  @Test
  void aCodeSpanHoldsTheWholeNameEvenWithBackticks() {
    String hostile = "a` [click](https://example.com) **b** `c``d";
    String markdown = "- " + SafeText.code(hostile) + "\n";
    var list = (ListBlock) MarkdownParser.parse(markdown).getFirst();
    assertThat(list.items().getFirst()).containsExactly(new Code(hostile));
  }

  @Test
  void aNameWithTooManyBackticksIsStillOneCodeSpan() {
    String hostile = "x" + "`".repeat(40) + "y";
    var list = (ListBlock) MarkdownParser.parse("- " + SafeText.code(hostile)).getFirst();
    assertThat(list.items().getFirst()).containsExactly(new Code("x" + "\\u0060".repeat(40) + "y"));
  }

  @Test
  void aNameWithALineBreakStaysInOneListItem() {
    String hostile = "a\n# Heading\n- item";
    var blocks = MarkdownParser.parse("- " + SafeText.code(hostile) + "\n");
    assertThat(blocks).hasSize(1);
    var list = (ListBlock) blocks.getFirst();
    assertThat(list.items()).hasSize(1);
  }
}
