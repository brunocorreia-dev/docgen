package io.github.brunocorreiadev.docgen.backend.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/** Logback converter ({@code %maskedMsg}) that masks sensitive values in log messages. */
public class MaskingMessageConverter extends MessageConverter {

  @Override
  public String convert(ILoggingEvent event) {
    return SensitiveDataMasker.mask(super.convert(event));
  }
}
