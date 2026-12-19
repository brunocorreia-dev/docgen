package io.github.brunocorreiadev.docgen.api.security;

import java.util.Locale;
import java.util.Set;

/**
 * The only {@code Host} and {@code Origin} values the API accepts (D-31).
 *
 * <p>The {@code Host} check stops DNS rebinding: a page on {@code evil.example} that re-points its
 * name to 127.0.0.1 still sends {@code Host: evil.example}. The {@code Origin} check stops other
 * pages, including other local web apps on another port, from sending state-changing requests.
 * Matching is exact, port included; only the host name's letter case is ignored.
 */
final class LoopbackOrigins {

  private static final Set<String> LOOPBACK_NAMES = Set.of("127.0.0.1", "localhost", "[::1]");

  private LoopbackOrigins() {}

  /** {@code 127.0.0.1:7311}, {@code localhost:7311} or {@code [::1]:7311} for port 7311. */
  static boolean isAllowedHost(String host, int port) {
    if (host == null) {
      return false;
    }
    int colon = host.lastIndexOf(':');
    if (colon <= 0 || colon == host.length() - 1) {
      return false;
    }
    String name = host.substring(0, colon).toLowerCase(Locale.ROOT);
    return LOOPBACK_NAMES.contains(name) && host.substring(colon + 1).equals(String.valueOf(port));
  }

  /** {@code http://} followed by an allowed host; {@code null} and the literal "null" fail. */
  static boolean isAllowedOrigin(String origin, int port) {
    if (origin == null || !origin.regionMatches(true, 0, "http://", 0, 7)) {
      return false;
    }
    return isAllowedHost(origin.substring(7), port);
  }
}
