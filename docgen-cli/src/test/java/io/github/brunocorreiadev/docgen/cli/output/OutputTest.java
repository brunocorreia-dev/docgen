package io.github.brunocorreiadev.docgen.cli.output;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class OutputTest {

  private final StringWriter out = new StringWriter();
  private final StringWriter err = new StringWriter();

  private Output text(boolean color) {
    return new Output(new PrintWriter(out), new PrintWriter(err), false, color);
  }

  private Output json() {
    return new Output(new PrintWriter(out), new PrintWriter(err), true, false);
  }

  @Test
  void safeRemovesTerminalEscapesAndBidiOverrides() {
    // A file name that would clear the screen, and one that would display reversed (T-06).
    assertThat(Output.safe("evil\u001B[2Jname")).isEqualTo("evil\uFFFD[2Jname");
    assertThat(Output.safe("invoice\u202Efdp.exe")).isEqualTo("invoice\uFFFDfdp.exe");
    assertThat(Output.safe("bell\u0007")).isEqualTo("bell\uFFFD");
  }

  @Test
  void safeKeepsTextThatPeopleWrite() {
    assertThat(Output.safe("autenticação JWT — ok")).isEqualTo("autenticação JWT — ok");
    // The zero-width joiner builds emoji sequences and is harmless.
    assertThat(Output.safe("👩\u200D💻")).isEqualTo("👩\u200D💻");
    assertThat(Output.safe("a\tb")).isEqualTo("a b");
    assertThat(Output.safe(null)).isEmpty();
  }

  @Test
  void everyTextLineIsMadeSafe() {
    Output output = text(false);

    output.line("x\u001B]0;title\u0007");
    output.field("Name", "y\u001B[31m");
    output.table(List.of("A"), List.of(List.of("z\u001B[1m")));

    assertThat(out.toString()).doesNotContain("\u001B");
  }

  @Test
  void blocksKeepTheirLineBreaks() {
    text(false).block("first\nsecond\u001B[0m\n");

    assertThat(out.toString().lines()).containsExactly("first", "second\uFFFD[0m");
  }

  @Test
  void aJsonLineIsOneCompactDocumentWithTheSameEscaping() {
    json().jsonLine(Map.of("name", "a\u001B[2Jb", "items", List.of(1, 2)));

    assertThat(out.toString().lines()).hasSize(1);
    assertThat(out.toString()).doesNotContain("\u001B").contains("\\u001B");
  }

  @Test
  void jsonKeepsEveryCharacterOnAnOutputThatIsNotUtf8() {
    Output ascii = new Output(new PrintWriter(out), new PrintWriter(err), true, false, true);
    String value = "autenticação — 👩\u200D💻 \u001B[2J";

    ascii.json(Map.of("name", value));
    ascii.error("NOT_FOUND", value, null, 3);

    assertThat(out.toString() + err).matches("\\p{ASCII}+").doesNotContain("\u001B");
    JsonMapper parser = JsonMapper.builder().build();
    assertThat(parser.readTree(out.toString()).get("name").asString()).isEqualTo(value);
    assertThat(parser.readTree(err.toString()).get("error").get("message").asString())
        .isEqualTo(value);
  }

  @Test
  void stylesApplyOnlyWithColors() {
    assertThat(text(false).style(Style.RED, "x")).isEqualTo("x");
    assertThat(text(true).style(Style.RED, "x")).isEqualTo("\u001B[31mx\u001B[0m");
  }

  @Test
  void tablesAlignTheirColumns() {
    text(false)
        .table(
            List.of("ID", "NAME"),
            List.of(List.of("1", "short"), List.of("12345", "a longer name")));

    assertThat(out.toString().lines())
        .containsExactly("ID     NAME", "1      short", "12345  a longer name");
  }

  @Test
  void textErrorsGoToStandardErrorWithTheirHint() {
    text(false).error("NOT_FOUND", "No such project.", "List them.", 3);

    assertThat(out.toString()).isEmpty();
    assertThat(err.toString().lines())
        .containsExactly("error: No such project.", "hint: List them.");
  }

  @Test
  void jsonResultsAndErrorsAreValidDocuments() {
    Output output = json();
    output.json(Map.of("name", "evil\u001B[2J"));
    output.error("NOT_FOUND", "No such project.", null, 3);

    JsonNode result = JsonMapper.builder().build().readTree(out.toString());
    assertThat(result.get("name").asString()).isEqualTo("evil\u001B[2J");
    assertThat(out.toString()).doesNotContain("\u001B");
    JsonNode error = JsonMapper.builder().build().readTree(err.toString()).get("error");
    assertThat(error.get("code").asString()).isEqualTo("NOT_FOUND");
    assertThat(error.get("hint").isNull()).isTrue();
  }

  @Test
  void jsonEscapesWhatATerminalWouldActOnAndKeepsTheValue() {
    // C1 CSI and DEL pass a standard JSON serializer as they are, and so does a bidi override,
    // which would show this name reversed when the raw document is printed (T-06).
    String name = "a\u009B31m\u007Fb invoice\u202Efdp.exe 👩\u200D💻 ação";
    json().json(Map.of("name", name));

    String raw = out.toString();
    assertThat(raw)
        .doesNotContain("\u009B", "\u007F", "\u202E")
        .contains("\\u009B", "\\u007F", "\\u202E", "👩\u200D💻", "ação");
    assertThat(JsonMapper.builder().build().readTree(raw).get("name").asString()).isEqualTo(name);
  }

  @Test
  void warningsStayOutOfJsonOutput() {
    json().warn("ignored");
    text(false).warn("shown");

    assertThat(err.toString()).isEqualTo("warning: shown" + System.lineSeparator());
  }

  @Test
  void aDiffKeepsItsTabsAndLosesWhatCouldFoolTheReader() {
    StringWriter text = new StringWriter();
    new Output(new PrintWriter(text), new PrintWriter(new StringWriter()), false, false)
        .diff("@@ -1,1 +1,1 @@\n-\tone\n+\ttwo\r+hidden \u001B[2K\u202E\n");
    assertThat(text.toString().replace(System.lineSeparator(), "\n"))
        .isEqualTo("@@ -1,1 +1,1 @@\n-\tone\n+\ttwo\uFFFD+hidden \uFFFD[2K\uFFFD\n");

    StringWriter color = new StringWriter();
    new Output(new PrintWriter(color), new PrintWriter(new StringWriter()), false, true)
        .diff("-a\n+b\n c\n");
    assertThat(color.toString())
        .contains("\u001B[31m-a\u001B[0m", "\u001B[32m+b\u001B[0m")
        .contains(" c")
        .doesNotContain("m c");
  }
}
