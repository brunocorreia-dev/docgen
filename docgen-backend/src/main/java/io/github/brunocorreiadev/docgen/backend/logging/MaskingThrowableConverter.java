package io.github.brunocorreiadev.docgen.backend.logging;

import ch.qos.logback.classic.spi.IThrowableProxy;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;

/** Logback converter ({@code %maskedEx}) that masks sensitive values in stack traces. */
public class MaskingThrowableConverter extends ExtendedWhitespaceThrowableProxyConverter {

  @Override
  protected String throwableProxyToString(IThrowableProxy tp) {
    return SensitiveDataMasker.mask(super.throwableProxyToString(tp));
  }
}
