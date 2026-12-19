package io.github.brunocorreiadev.docgen.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FormatsTest {

  @Test
  void bytesUseBinaryUnitsWithOneDecimal() {
    assertThat(Formats.bytes(0)).isEqualTo("0 B");
    assertThat(Formats.bytes(1023)).isEqualTo("1023 B");
    assertThat(Formats.bytes(1536)).isEqualTo("1.5 KiB");
    assertThat(Formats.bytes(5L * 1024 * 1024)).isEqualTo("5.0 MiB");
    assertThat(Formats.bytes(Long.MAX_VALUE)).endsWith("TiB");
  }

  @Test
  void countsAgreeWithTheNoun() {
    assertThat(Formats.count(1, "file")).isEqualTo("1 file");
    assertThat(Formats.count(0, "file")).isEqualTo("0 files");
    assertThat(Formats.count(2, "path")).isEqualTo("2 paths");
  }
}
