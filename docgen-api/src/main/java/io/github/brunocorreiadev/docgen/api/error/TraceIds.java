package io.github.brunocorreiadev.docgen.api.error;

import jakarta.servlet.http.HttpServletRequest;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Per-request trace id: 16 hex characters, shown in error bodies and written to the log (MDC key
 * {@value #MDC_KEY}), so a user can report an error and the log line can be found.
 */
public final class TraceIds {

  public static final String MDC_KEY = "traceId";

  /** Request attribute holding the id of the current request. */
  public static final String ATTRIBUTE = TraceIds.class.getName();

  private static final SecureRandom RANDOM = new SecureRandom();

  private TraceIds() {}

  public static String next() {
    byte[] bytes = new byte[8];
    RANDOM.nextBytes(bytes);
    return HexFormat.of().formatHex(bytes);
  }

  /** The id assigned to {@code request} by the security filter, or a new one. */
  public static String of(HttpServletRequest request) {
    Object id = request.getAttribute(ATTRIBUTE);
    return id instanceof String text ? text : next();
  }
}
