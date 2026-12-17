package io.github.brunocorreiadev.docgen.desktop.markdown;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Block;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Code;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.CodeBlock;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Heading;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.ImagePlaceholder;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Link;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.ListBlock;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Paragraph;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Quote;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Rule;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Table;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Text;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The Markdown model DocGen renders (D-13): structure kept, nothing loadable. */
class MarkdownParserTest {

  @Test
  void readsTheBlocksOfAGeneratedReadme() {
    List<Block> blocks =
        MarkdownParser.parse(
            """
            # Sample

            A **Java** app built with `Maven`.

            ## Build

            1. Install
            2. Run

            - one
            - two
              continued

            > Note: it is *small*.

            ```bash
            ./mvnw verify
            ```

            ---

            | Name | Value |
            |---|---|
            | a | `b` |
            """);

    assertThat(blocks)
        .extracting(Block::getClass)
        .containsExactly(
            Heading.class,
            Paragraph.class,
            Heading.class,
            ListBlock.class,
            ListBlock.class,
            Quote.class,
            CodeBlock.class,
            Rule.class,
            Table.class);
    assertThat(((Paragraph) blocks.get(1)).content())
        .containsExactly(
            new Text("A ", false, false),
            new Text("Java", true, false),
            new Text(" app built with ", false, false),
            new Code("Maven"),
            new Text(".", false, false));
    ListBlock ordered = (ListBlock) blocks.get(3);
    assertThat(ordered.ordered()).isTrue();
    assertThat(ordered.items()).hasSize(2);
    assertThat(MarkdownParser.plainText(((ListBlock) blocks.get(4)).items().get(1)))
        .isEqualTo("two continued");
    assertThat(((CodeBlock) blocks.get(6))).isEqualTo(new CodeBlock("bash", "./mvnw verify"));
    Table table = (Table) blocks.get(8);
    assertThat(table.header()).hasSize(2);
    assertThat(table.rows().getFirst().get(1)).containsExactly(new Code("b"));
  }

  @Test
  void imagesBecomePlaceholdersAndLinksKeepTheirAddressAsText() {
    List<Block> blocks =
        MarkdownParser.parse(
            "![tracker](https://example.com/pixel.png?u=1) see [docs](https://example.com \"t\")");

    assertThat(((Paragraph) blocks.getFirst()).content())
        .containsExactly(
            new ImagePlaceholder("tracker", "https://example.com/pixel.png?u=1"),
            new Text(" see ", false, false),
            new Link("docs", "https://example.com"));
  }

  @Test
  void htmlIsShownAsTextNeverInterpreted() {
    String html = "<img src=\"https://example.com/x.png\"> <script>alert(1)</script>";

    List<Block> blocks = MarkdownParser.parse(html);

    assertThat(blocks).singleElement().isInstanceOf(Paragraph.class);
    assertThat(MarkdownParser.plainText(((Paragraph) blocks.getFirst()).content())).isEqualTo(html);
  }

  @Test
  void escapesAndUnderscoresInsideWordsStayText() {
    List<Block> blocks = MarkdownParser.parse("snake_case_name and \\*not emphasis\\*");

    assertThat(((Paragraph) blocks.getFirst()).content())
        .containsExactly(new Text("snake_case_name and *not emphasis*", false, false));
  }

  @Test
  void anUnclosedFenceRunsToTheEnd() {
    assertThat(MarkdownParser.parse("```\ncode\nmore"))
        .containsExactly(new CodeBlock("", "code\nmore"));
  }

  @Test
  void deepQuotesAreBounded() {
    List<Block> blocks = MarkdownParser.parse(">".repeat(50) + " deep");

    Block current = blocks.getFirst();
    int depth = 0;
    while (current instanceof Quote quote) {
      depth++;
      current = quote.content().getFirst();
    }
    assertThat(depth).isEqualTo(MarkdownParser.MAX_QUOTE_DEPTH);
  }

  @Test
  void hostileInputStaysFast() {
    String brackets = "[".repeat(200_000) + "`".repeat(200_000) + "*_".repeat(100_000);

    long start = System.nanoTime();
    List<Block> blocks = MarkdownParser.parse(brackets);

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    assertThat(blocks).hasSize(1);
  }

  @Test
  void linksNestedInLabelsStopRecursingAtTheLimit() {
    int levels = 500; // within MAX_SPAN, far beyond MAX_INLINE_DEPTH
    String nested = "[".repeat(levels) + "x" + "](u)".repeat(levels);

    List<Block> blocks = MarkdownParser.parse(nested);

    Link outer = (Link) ((Paragraph) blocks.getFirst()).content().getFirst();
    assertThat(outer.destination()).isEqualTo("u");
    // Below the limit the label is kept as written, brackets included.
    assertThat(outer.text()).contains("[").endsWith("](u)");
  }

  @Test
  void aFewNestedLinksStillShowOnlyTheirText() {
    List<Block> blocks = MarkdownParser.parse("[[inner](a) outer](b)");

    assertThat(((Paragraph) blocks.getFirst()).content())
        .containsExactly(new Link("inner outer", "b"));
  }
}
