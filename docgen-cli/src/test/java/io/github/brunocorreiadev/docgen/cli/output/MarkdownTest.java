package io.github.brunocorreiadev.docgen.cli.output;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MarkdownTest {

  @ParameterizedTest
  @CsvSource(
      delimiter = '~',
      quoteCharacter = '"',
      value = {
        "a | b ~ a \\| b",
        "<img src=x> ~ \\<img src=x\\>",
        "[text](http://example.com) ~ \\[text\\](http://example.com)",
        "`code` and *bold* ~ \\`code\\` and \\*bold\\*",
        "C:\\folder ~ C:\\\\folder",
        "&lt; and R&D & more ~ \\&lt; and R\\&D & more",
        "DOCGEN_ENGINE_COMMAND ~ DOCGEN_ENGINE_COMMAND",
        "_emphasis_ ~ \\_emphasis\\_",
        "ação_única ~ ação_única",
      })
  void aTextShowsAsItIs(String text, String escaped) {
    assertThat(Markdown.escape(text)).isEqualTo(escaped);
  }

  @Test
  void aLineBreakOrAnEscapeSequenceDoesNotLeaveItsLine() {
    assertThat(Markdown.escape("one\n# two\u001B[31m"))
        .doesNotContain("\n")
        .doesNotContain("\u001B");
  }

  @Test
  void aDocumentHasOneBlankLineBetweenItsParts() {
    Markdown document =
        new Markdown()
            .heading(1, "Report of *a*")
            .paragraph("# not a heading")
            .bullets(List.of("one", "- two", "3. three", "4) four", "5 five"))
            .table(List.of("A", "B"), List.of(List.of("1", "x|y"), List.of("- 2", "")));

    assertThat(document)
        .hasToString(
            """
            # Report of \\*a\\*

            \\# not a heading

            - one
            - \\- two
            - 3\\. three
            - 4\\) four
            - 5 five

            | A | B |
            |---|---|
            | 1 | x\\|y |
            | - 2 |  |
            """);
  }

  @Test
  void aQuotedTextKeepsItsLinesAndNoneOfThemIsAHeading() {
    assertThat(new Markdown().quote("# One\n\n- two <b>\n"))
        .hasToString("> \\# One\n>\n> \\- two \\<b\\>\n");
  }

  @Test
  void whatLooksLikeASecretIsLeftOut() {
    String key = "-----BEGIN " + "PRIVATE KEY-----\nzebracorn\n-----END " + "PRIVATE KEY-----";

    Markdown document =
        new Markdown()
            .paragraph("use password=zebracorn here")
            .quote("the key is\n" + key + "\nas always")
            .table(List.of("Value"), List.of(List.of("token: zebracorn")));

    assertThat(document.toString())
        .doesNotContain("zebracorn")
        .contains("use password=\\[REDACTED\\] here", "> as always");
  }

  @Test
  void anEmptyListLeavesNothingBehind() {
    assertThat(new Markdown().bullets(List.of()).paragraph("")).hasToString("");
  }
}
