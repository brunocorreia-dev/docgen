package io.github.brunocorreiadev.docgen.backend.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Logback converter ({@code %maskedMsg}) that masks sensitive values in log messages and keeps each
 * message on one line: a message can carry text DocGen did not write (an engine's error, a file
 * name), and a line break in it could forge a log line that looks like DocGen's own.
 */
public class MaskingMessageConverter extends MessageConverter {

  @Override
  public String convert(ILoggingEvent event) {
    return singleLine(SensitiveDataMasker.mask(super.convert(event)));
  }

  /** Line breaks and other control characters except tab as visible escapes. */
  static String singleLine(String text) {
    if (text == null || text.chars().noneMatch(MaskingMessageConverter::escaped)) {
      return text;
    }
    StringBuilder out = new StringBuilder(text.length() + 8);
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        default -> {
          if (escaped(c)) {
            out.append(String.format("\\u%04X", (int) c));
          } else {
            out.append(c);
          }
        }
      }
    }
    return out.toString();
  }

  private static boolean escaped(int c) {
    return (Character.isISOControl(c) && c != '\t') || c == '\u2028' || c == '\u2029';
  }
}
