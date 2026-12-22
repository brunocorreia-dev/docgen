package io.github.brunocorreiadev.docgen.backend.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CodeTermsTest {

  @Test
  void namesGiveThemselvesAndTheirWords() {
    assertThat(CodeTerms.of("RepositoryPathPolicy"))
        .containsExactly("repositorypathpolicy", "repository", "path", "policy");
    assertThat(CodeTerms.of("parseHTTPHeader2(x)"))
        .containsExactly("parsehttpheader2", "parse", "http", "header2");
    assertThat(CodeTerms.of("MAX_FILE_BYTES snake_case kebab-case"))
        .containsExactly("max", "file", "bytes", "snake", "case", "kebab", "case");
  }

  @Test
  void wordsWithoutHumpsAreNotRepeated() {
    assertThat(CodeTerms.of("Autenticação JWT no serviço"))
        .containsExactly("autenticacao", "jwt", "servico");
    assertThat(CodeTerms.of("")).isEmpty();
  }
}
