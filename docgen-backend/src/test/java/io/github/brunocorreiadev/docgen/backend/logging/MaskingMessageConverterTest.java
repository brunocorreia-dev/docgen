package io.github.brunocorreiadev.docgen.backend.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;

/** A message cannot forge a log line, and keeps its secrets masked (T-09). */
class MaskingMessageConverterTest {

  private static String convert(String format, Object... arguments) {
    LoggerContext context = new LoggerContext();
    LoggingEvent event =
        new LoggingEvent(
            MaskingMessageConverterTest.class.getName(),
            context.getLogger("test"),
            Level.WARN,
            format,
            null,
            arguments);
    return new MaskingMessageConverter().convert(event);
  }

  @Test
  void aLineBreakInAnArgumentCannotStartAForgedLine() {
    String forged =
        "boom\n2026-12-11T00:00:00.000Z  INFO [main] docgen : user approved write\r\u2028x\u0007";

    String line = convert("Engine did not start: {}", forged);

    assertThat(line)
        .doesNotContain("\n", "\r", "\u2028", "\u0007")
        .isEqualTo(
            "Engine did not start: boom\\n2026-12-11T00:00:00.000Z  INFO [main] docgen : user"
                + " approved write\\r\\u2028x\\u0007");
  }

  @Test
  void tabsAndOrdinaryTextAreKept() {
    assertThat(convert("a\tb {}", "c")).isEqualTo("a\tb c");
    assertThat(MaskingMessageConverter.singleLine(null)).isNull();
  }

  @Test
  void secretsAreStillMasked() {
    String token = "a".repeat(64);

    assertThat(convert("token {}\nnext", token)).isEqualTo("token ****\\nnext");
  }
}
