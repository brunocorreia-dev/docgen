package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TermsTest {

  @Test
  void foldingIgnoresCaseAccentsAndPunctuation() {
    assertThat(Terms.fold("Autenticação JWT!")).isEqualTo("autenticacao jwt");
    assertThat(Terms.fold("  Ação — reação  ")).isEqualTo("acao reacao");
    assertThat(Terms.fold("ﬁle")).as("compatibility forms").isEqualTo("file");
    assertThat(Terms.fold("...")).isEmpty();
  }

  @Test
  void termsKeepOrderAndRepetitionAndDropStopWords() {
    assertThat(Terms.of("A decisão de usar JWT, e a decisão do token"))
        .containsExactly("decisao", "usar", "jwt", "decisao", "token");
    assertThat(Terms.of("The cache of the API")).containsExactly("cache", "api");
  }

  @Test
  void aLoneLetterIsDroppedButALoneDigitIsKept() {
    assertThat(Terms.of("fase 5 x")).containsExactly("fase", "5");
  }

  @Test
  void aLongWordIsCutToTheColumnSize() {
    String word = "a".repeat(100);

    assertThat(Terms.of(word)).singleElement().asString().hasSize(Terms.MAX_TERM_LENGTH);
  }

  @Test
  void lettersOfOtherScriptsAreTerms() {
    assertThat(Terms.of("日本語 テスト")).containsExactly("日本語", "テスト");
  }
}
