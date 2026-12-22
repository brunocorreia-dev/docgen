package io.github.brunocorreiadev.docgen.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.github.brunocorreiadev.docgen.backend.knowledge.Chunker.Chunk;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** How files are cut (B6-T4). */
class ChunkerTest {

  private static String method(String name, int lines) {
    return "  void "
        + name
        + "() {\n"
        + IntStream.range(0, lines)
            .mapToObj(i -> "    call" + i + "();\n")
            .collect(Collectors.joining())
        + "  }\n";
  }

  /** Whatever the cut, no line with content may be lost or repeated. */
  private static void assertCovers(String content, List<Chunk> chunks) {
    String[] lines = content.split("\n", -1);
    int next = 1;
    for (Chunk chunk : chunks) {
      assertThat(chunk.startLine()).isGreaterThanOrEqualTo(next);
      for (int i = next; i < chunk.startLine(); i++) {
        assertThat(lines[i - 1]).as("line " + i).isBlank();
      }
      assertThat(chunk.text())
          .isEqualTo(
              String.join("\n", List.of(lines).subList(chunk.startLine() - 1, chunk.endLine())));
      next = chunk.endLine() + 1;
    }
    for (int i = next; i <= lines.length; i++) {
      assertThat(lines[i - 1]).as("line " + i).isBlank();
    }
  }

  @Test
  void aSmallFileIsOneChunkLabelledByItsDeclaration() {
    String content =
        "package a;\n\nimport b.C;\n\n/** Says class. */\npublic final class App {\n}\n";

    List<Chunk> chunks = Chunker.chunk("App.java", content);

    assertThat(chunks).hasSize(1);
    assertThat(chunks.getFirst())
        .returns(1, Chunk::startLine)
        .returns(7, Chunk::endLine)
        .returns("public final class App", Chunk::label);
  }

  @Test
  void codeIsCutBetweenMethodsNotInsideThem() {
    String content =
        "class App {\n\n"
            + method("first", 50)
            + "\n"
            + method("second", 50)
            + "\n"
            + method("third", 50)
            + "}\n";

    List<Chunk> chunks = Chunker.chunk("App.java", content);

    assertCovers(content, chunks);
    assertThat(chunks)
        .extracting(Chunk::label)
        .containsExactly("class App", "void second()", "void third()");
    assertThat(chunks.get(1).text()).startsWith("  void second() {").endsWith("  }");
  }

  @Test
  void aBlockWithoutBlankLinesIsCutAtTheLimit() {
    String content = "x = 1\n".repeat(200);

    List<Chunk> chunks = Chunker.chunk("a.py", content);

    assertCovers(content, chunks);
    assertThat(chunks).extracting(Chunk::endLine).containsExactly(80, 160, 200);
  }

  @Test
  void markdownIsCutAtHeadingsOutsideCode() {
    String filler = "text\n".repeat(10);
    String content =
        "# Guide\n"
            + filler
            + "## Install\n```bash\n# not a heading\n"
            + filler
            + "```\n## Use\n"
            + filler;

    List<Chunk> chunks = Chunker.chunk("docs/guide.md", content);

    assertCovers(content, chunks);
    assertThat(chunks).extracting(Chunk::label).containsExactly("Guide", "Install", "Use");
  }

  @Test
  void shortSectionsStayTogetherAndLongOnesKeepTheirHeading() {
    String content = "# A\n\none\n\n## B\n\n" + "line\n".repeat(100);

    List<Chunk> chunks = Chunker.chunk("a.md", content);

    assertCovers(content, chunks);
    assertThat(chunks).extracting(Chunk::label).containsExactly("A", "B");
  }

  @Test
  void windowsLineEndingsKeepTheLineNumbers() {
    List<Chunk> chunks = Chunker.chunk("a.txt", "one\r\n\r\nthree\r\n");

    assertThat(chunks).containsExactly(new Chunk(1, 3, null, "one\n\nthree"));
  }

  @Test
  void anEmptyFileHasNoChunks() {
    assertThat(Chunker.chunk("a.txt", "")).isEmpty();
    assertThat(Chunker.chunk("a.txt", "\n \n\n")).isEmpty();
  }

  @Test
  void hugeLinesAreCutAndHostileFilesTakeLinearTime() {
    int size = 250_000;
    List<Chunk> line = Chunker.chunk("a.js", "x".repeat(size));
    assertThat(line)
        .singleElement()
        .extracting(c -> c.text().length())
        .isEqualTo(Chunker.MAX_CHARS);

    assertTimeoutPreemptively(
        Duration.ofSeconds(10),
        () -> {
          for (String unit :
              List.of("\n", " \n", "#\n", "# a\n", "```\n", "a(\n", "\t", " ", "(")) {
            Chunker.chunk("a.md", unit.repeat(size / unit.length()));
            Chunker.chunk("a.java", unit.repeat(size / unit.length()));
          }
        });
  }
}
