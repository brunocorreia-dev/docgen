package io.github.brunocorreiadev.docgen.cli.doctor;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ShareableTest {

  private final Shareable shareable = new Shareable(List.of(Path.of("work-of-ana")), "ana.lima");

  @ParameterizedTest
  @ValueSource(
      strings = {
        "The files in /home/ana/DocGen could not be checked.",
        "Look at ~/client/contract.md first.",
        "Could not open 'C:\\Users\\Ana Lima\\client\\notes.txt'.",
        "Could not open D:/client/notes.txt",
        "The vault is \\\\server\\client.",
        "(/etc/client/notes)",
        "It is work-of-ana/notes.txt.",
      })
  void aTextWithAPathOfThisMachineIsLeftOutWhole(String text) {
    assertThat(shareable.of(text)).isEqualTo(Shareable.LEFT_OUT);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Install Ollama from https://ollama.com and start it.",
        "2 missing and 1 changed files: engine/docgen-engine, legal/LICENSE",
        "Look for the reason at the end of logs/docgen.log, in the data directory.",
        "Running at http://127.0.0.1:8571, contract 0.7.0-draft.",
        "Linux 6.18, amd64",
        "Read and/or write",
        "bananas are not ana",
      })
  void aTextWithoutOneStaysAsItIs(String text) {
    assertThat(shareable.of(text)).isEqualTo(text);
  }

  @Test
  void theNameOfTheAccountIsReplacedWhereverItIsAWord() {
    assertThat(shareable.of("ana.lima/model:latest, by ANA.LIMA"))
        .isEqualTo("<user>/model:latest, by <user>");
    assertThat(shareable.of("ana.limao")).isEqualTo("ana.limao");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", " ", "root", "Administrator", "ollama"})
  void anAccountNameThatSaysNothingAboutAPersonIsNoReasonToChangeAText(String user) {
    assertThat(new Shareable(List.of(), user).of("Ollama has no root"))
        .isEqualTo("Ollama has no root");
  }

  @Test
  void whatLooksLikeASecretIsMasked() {
    String digits = "0123456789abcdef".repeat(4);

    assertThat(shareable.of("token=abc123 " + digits + " Bearer xyz"))
        .doesNotContain("abc123", digits, "xyz");
  }

  @Test
  void whatWasNotSaidStaysUnsaid() {
    assertThat(shareable.of(null)).isNull();
  }
}
