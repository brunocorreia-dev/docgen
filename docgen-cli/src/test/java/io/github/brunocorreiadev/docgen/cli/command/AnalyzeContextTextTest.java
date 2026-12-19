package io.github.brunocorreiadev.docgen.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.IncludedFile;
import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * The "Sent to the model" section of {@code docgen analyze}: what left the machine, file by file.
 */
class AnalyzeContextTextTest {

  private final StringWriter out = new StringWriter();
  private final Output output =
      new Output(new PrintWriter(out), new PrintWriter(new StringWriter()), false, false);

  @Test
  void everyFileSentAndEveryPathHeldBackIsListed() {
    ContextPackage.Report context =
        new ContextPackage.Report(
            List.of(new IncludedFile("src/b.js", 120, 1), new IncludedFile("a.json", 80, 0)),
            List.of(
                new ExcludedEntry(".env", ExclusionReason.SENSITIVE_FILE),
                new ExcludedEntry("node_modules", ExclusionReason.DEFAULT_DIRECTORY)),
            200,
            false);

    AnalyzeCommand.printContext(output, context, 1);

    assertThat(out.toString())
        .contains("Included:      2 files, 200 B")
        .contains("Redacted:      1 secret")
        .containsPattern("a\\.json\\s+80 B\\s+0")
        .containsPattern("src/b\\.js\\s+120 B\\s+1")
        .containsPattern("\\.env\\s+SENSITIVE_FILE")
        .doesNotContain("more;");
  }

  @Test
  void aLargeContextListsTheFirstFilesAndPointsAtTheJsonForTheRest() {
    List<IncludedFile> included =
        IntStream.range(0, AnalyzeCommand.LISTED + 5)
            .mapToObj(i -> new IncludedFile("src/f%02d.js".formatted(i), 10, 0))
            .toList();

    AnalyzeCommand.printContext(
        output, new ContextPackage.Report(included, List.of(), 250, false), 3);

    assertThat(out.toString())
        .contains("summarized in 3 parts", "src/f00.js", "src/f19.js")
        .doesNotContain("src/f20.js")
        .contains("... and 5 more; '--output json' lists them all.");
  }

  @Test
  void aFileNameCannotDriveTheTerminal() {
    // A repository can hold a file whose name clears the screen when printed raw (T-06).
    ContextPackage.Report context =
        new ContextPackage.Report(
            List.of(new IncludedFile("evil\u001B[2J.js", 10, 0)), List.of(), 10, false);

    AnalyzeCommand.printContext(output, context, 1);

    assertThat(out.toString()).doesNotContain("\u001B").contains("evil\uFFFD[2J.js");
  }
}
