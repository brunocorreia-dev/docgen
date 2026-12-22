package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class SnippetsTest {

  @Test
  void theFirstLineWithATermIsShownAccentsIncluded() {
    String body = "# Contexto\n\nNada aqui.\nUsamos autenticação por JWT.\nOutra autenticação.";

    assertThat(Snippets.of(body, Set.of("autenticacao"))).isEqualTo("Usamos autenticação por JWT.");
  }

  @Test
  void withoutATermTheFirstLineWithTextIsShown() {
    assertThat(Snippets.of("\n\n  First line  \nSecond", Set.of("absent"))).isEqualTo("First line");
    assertThat(Snippets.of("", Set.of("x"))).isEmpty();
  }

  @Test
  void aLongLineIsCutAroundTheTerm() {
    String line = "x ".repeat(150) + "needle " + "y ".repeat(150);

    String snippet = Snippets.of(line, Set.of("needle"));

    assertThat(snippet).startsWith("…").endsWith("…").contains("needle");
    assertThat(snippet.length()).isLessThanOrEqualTo(Snippets.MAX_LENGTH + 2);
  }

  @Test
  void controlAndInvisibleCharactersAreNotShown() {
    assertThat(Snippets.of("esc\u001B[31m red \u202E txt", Set.of("red")))
        .isEqualTo("esc [31m red   txt");
  }
}
