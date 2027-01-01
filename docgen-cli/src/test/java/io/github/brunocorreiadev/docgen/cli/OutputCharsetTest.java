package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class OutputCharsetTest {

  @ParameterizedTest
  @CsvSource({
    "437, IBM437",
    "850, IBM850",
    "932, windows-31j",
    "1252, windows-1252",
    "65001, UTF-8"
  })
  void knowsTheCodePagesOfWindows(int codePage, String charset) {
    assertThat(OutputCharset.ofCodePage(codePage))
        .hasValueSatisfying(found -> assertThat(found.name()).isEqualTo(charset));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 1, 99_999})
  void hasNoneForAProcessWithoutAConsole(int codePage) {
    assertThat(OutputCharset.ofCodePage(codePage)).isEmpty();
  }

  /** PowerShell in Portuguese reads the pipe in 850, and Java would write it in 1252. */
  @Test
  void theCodePageOfTheSystemWouldChangeTheAccents() {
    String note = "Irrigação às 5 mm";
    byte[] written = note.getBytes(OutputCharset.ofCodePage(850).orElseThrow());

    assertThat(new String(written, OutputCharset.ofCodePage(850).orElseThrow())).isEqualTo(note);
    assertThat(
            new String(
                note.getBytes(OutputCharset.ofCodePage(1252).orElseThrow()),
                OutputCharset.ofCodePage(850).orElseThrow()))
        .isNotEqualTo(note);
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void isTheOneOfJavaOnTheOtherSystems() {
    PrintStream latin1 =
        new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.ISO_8859_1);

    assertThat(OutputCharset.of(latin1)).isEqualTo(StandardCharsets.ISO_8859_1);
  }
}
