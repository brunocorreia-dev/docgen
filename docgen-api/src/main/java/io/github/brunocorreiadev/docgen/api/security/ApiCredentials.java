package io.github.brunocorreiadev.docgen.api.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The secrets of one server run (D-31): the bearer token, the launch codes and the GUI sessions.
 *
 * <p>Everything lives in memory and dies with the process, so stopping the server revokes every
 * credential. The token is generated at start and published only through the owner-only discovery
 * file (ADR 0013). Launch codes are single use and expire after {@link #LAUNCH_CODE_TTL}.
 *
 * <p>Codes and sessions are stored as SHA-256 hashes and looked up by the hash of what the client
 * sent, so a lookup's timing reveals nothing about a valid secret, and a heap dump holds no usable
 * session. The token is compared with {@link MessageDigest#isEqual}, which takes the same time for
 * any value of the same length.
 */
@Component
public class ApiCredentials {

  /**
   * How long a launch code from {@code docgen ui} stays valid (frontend-integration, section 1).
   */
  public static final Duration LAUNCH_CODE_TTL = Duration.ofSeconds(60);

  /** Name of the GUI session cookie (contract: {@code cookieAuth}). */
  public static final String SESSION_COOKIE = "docgen_session";

  /** Codes not yet redeemed; more requests than this replace the oldest code. */
  static final int MAX_PENDING_CODES = 8;

  /** Open GUI sessions (browser tabs that logged in); beyond this the oldest session ends. */
  static final int MAX_SESSIONS = 32;

  private static final SecureRandom RANDOM = new SecureRandom();

  private final Clock clock;
  private final String token;
  private final byte[] tokenBytes;
  // Insertion order = age, so the oldest entry is the first one evicted.
  private final Map<String, Instant> pendingCodes = new LinkedHashMap<>();
  private final Map<String, Instant> sessions = new LinkedHashMap<>();

  public ApiCredentials(Clock clock) {
    this.clock = clock;
    this.token = randomSecret(32);
    this.tokenBytes = token.getBytes(StandardCharsets.US_ASCII);
  }

  /** The bearer token of this run, for the discovery file only. Never log it. */
  public String serverToken() {
    return token;
  }

  /** Whether {@code presented} is this run's token; constant time for equal lengths. */
  public boolean isServerToken(String presented) {
    return presented != null
        && MessageDigest.isEqual(presented.getBytes(StandardCharsets.US_ASCII), tokenBytes);
  }

  /** A new single-use code for {@code docgen ui}: 128 random bits, 22 characters. */
  public synchronized String issueLaunchCode() {
    dropExpiredCodes();
    String code = randomSecret(16);
    putBounded(pendingCodes, hash(code), clock.instant().plus(LAUNCH_CODE_TTL), MAX_PENDING_CODES);
    return code;
  }

  /**
   * Redeems a launch code for a new session.
   *
   * @return the session secret for the cookie, or empty when the code is unknown, used or expired
   */
  public synchronized Optional<String> redeemLaunchCode(String code) {
    dropExpiredCodes();
    if (code == null || pendingCodes.remove(hash(code)) == null) {
      return Optional.empty();
    }
    String session = randomSecret(32);
    putBounded(sessions, hash(session), clock.instant(), MAX_SESSIONS);
    return Optional.of(session);
  }

  /** The principal of a session cookie, or empty when the session does not exist. */
  public synchronized Optional<ApiPrincipal> session(String cookieValue) {
    if (cookieValue == null || cookieValue.isEmpty()) {
      return Optional.empty();
    }
    String hash = hash(cookieValue);
    return sessions.containsKey(hash)
        ? Optional.of(new ApiPrincipal(ApiPrincipal.Kind.SESSION, sessionKey(hash)))
        : Optional.empty();
  }

  /**
   * Whether {@code principal} still holds: the token lasts as long as the server, a session until
   * it ends. A long request, such as an event stream, checks this to end with its session.
   */
  public synchronized boolean isActive(ApiPrincipal principal) {
    if (principal.kind() == ApiPrincipal.Kind.TOKEN) {
      return true;
    }
    return sessions.keySet().stream().anyMatch(hash -> sessionKey(hash).equals(principal.key()));
  }

  /** Ends a session; unknown values are ignored. */
  public synchronized void endSession(String cookieValue) {
    if (cookieValue != null) {
      sessions.remove(hash(cookieValue));
    }
  }

  synchronized int openSessions() {
    return sessions.size();
  }

  private void dropExpiredCodes() {
    Instant now = clock.instant();
    pendingCodes.values().removeIf(expiry -> !now.isBefore(expiry));
  }

  private static void putBounded(Map<String, Instant> map, String key, Instant value, int max) {
    map.put(key, value);
    Iterator<String> oldest = map.keySet().iterator();
    while (map.size() > max) {
      oldest.next();
      oldest.remove();
    }
  }

  // The principal's key names the session without being its secret: a prefix of its hash.
  private static String sessionKey(String hash) {
    return "session:" + hash.substring(0, 12);
  }

  private static String randomSecret(int bytes) {
    byte[] secret = new byte[bytes];
    RANDOM.nextBytes(secret);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
  }

  private static String hash(String secret) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is part of every Java runtime", e);
    }
  }
}
