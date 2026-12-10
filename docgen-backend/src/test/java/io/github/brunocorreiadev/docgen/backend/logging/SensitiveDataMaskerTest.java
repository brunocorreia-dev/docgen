package io.github.brunocorreiadev.docgen.backend.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SensitiveDataMaskerTest {

  private static final String HEX_TOKEN =
      "3f9a1c0e7b6d5a4f3e2d1c0b9a8f7e6d5c4b3a2f1e0d9c8b7a6f5e4d3c2b1a09";

  @Test
  void masksBearerToken() {
    assertThat(SensitiveDataMasker.mask("Authorization: Bearer abc.DEF-123_xyz"))
        .isEqualTo("Authorization: Bearer ****")
        .doesNotContain("abc.DEF");
  }

  @Test
  void masksPasswordInUrl() {
    assertThat(SensitiveDataMasker.mask("pull https://bruno:s3cr3t!x@registry.example/v2"))
        .isEqualTo("pull https://bruno:****@registry.example/v2")
        .doesNotContain("s3cr3t");
    assertThat(SensitiveDataMasker.mask("see https://example.org/a:b@c"))
        .as("a colon in the path is not a password")
        .isEqualTo("see https://example.org/a:b@c");
  }

  @Test
  void masksBasicCredentials() {
    assertThat(SensitiveDataMasker.mask("Authorization: Basic dXNlcjpwYXNz"))
        .isEqualTo("Authorization: Basic ****");
  }

  @Test
  void masksInternalHexToken() {
    assertThat(SensitiveDataMasker.mask("engine token " + HEX_TOKEN + " issued"))
        .isEqualTo("engine token **** issued");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"token\": \"s3cr3t\"}|{\"token\": \"****\"}",
        "password=hunter2 user=bob|password=**** user=bob",
        "API_KEY: sk-live-123|API_KEY: ****",
        "secret=abc;next=1|secret=****;next=1"
      })
  void masksCredentialLikeKeys(String input, String expected) {
    assertThat(SensitiveDataMasker.mask(input)).isEqualTo(expected);
  }

  @Test
  void leavesOrdinaryTextUnchanged() {
    String text = "Project opened: /home/user/repo (42 files, tokenizer=default)";

    assertThat(SensitiveDataMasker.mask(text)).isEqualTo(text);
  }

  @Test
  void handlesNullAndEmpty() {
    assertThat(SensitiveDataMasker.mask(null)).isNull();
    assertThat(SensitiveDataMasker.mask("")).isEmpty();
  }
}
