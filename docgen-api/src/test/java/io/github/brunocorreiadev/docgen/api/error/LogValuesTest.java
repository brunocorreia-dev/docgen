package io.github.brunocorreiadev.docgen.api.error;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class LogValuesTest {

  @Test
  void anOrdinaryRequestIsWrittenAsItCame() {
    MockHttpServletRequest request =
        new MockHttpServletRequest("GET", "/api/v1/projects/a%C3%A7%C3%A3o");
    request.setQueryString("cursor=abc");

    assertThat(LogValues.requestLine(request)).isEqualTo("GET /api/v1/projects/a%C3%A7%C3%A3o");
  }

  @Test
  void aLineBreakCannotStartALogLineOfItsOwn() {
    MockHttpServletRequest request =
        new MockHttpServletRequest("GET", "/x\r\n2026-12-21 WARN forged line");

    assertThat(LogValues.requestLine(request))
        .isEqualTo("GET /x??2026-12-21 WARN forged line")
        .doesNotContain("\r", "\n");
  }

  @Test
  void terminalAndBidiControlsAreReplaced() {
    // ESC starts a terminal escape sequence; U+202E reverses what follows; U+2028 is a line
    // separator for some viewers; U+0085 (NEL) is a C1 line break.
    String value = "a\u001b[2Jb\u202Ec\u2028d\u0085e\u007ff";

    assertThat(LogValues.printable(value)).isEqualTo("a?[2Jb?c?d?e?f");
  }

  @Test
  void aCharacterOutsideAsciiIsReplacedButKeepsItsPlace() {
    assertThat(LogValues.printable("ação")).isEqualTo("a??o");
  }

  @Test
  void aLongValueIsCut() {
    String value = "/" + "a".repeat(10_000);

    assertThat(LogValues.printable(value)).hasSize(LogValues.MAX_LENGTH + 3).endsWith("...");
  }

  @Test
  void aMissingValueIsADash() {
    assertThat(LogValues.printable(null)).isEqualTo("-");
  }
}
