package io.github.brunocorreiadev.docgen.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ApiCredentialsTest {

  private final MutableClock clock = new MutableClock(Instant.parse("2026-12-19T10:00:00Z"));
  private final ApiCredentials credentials = new ApiCredentials(clock);

  @Test
  void theServerTokenIsLongRandomAndComparedExactly() {
    String token = credentials.serverToken();
    // 32 random bytes in base64url without padding.
    assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
    assertThat(new ApiCredentials(clock).serverToken()).isNotEqualTo(token);

    assertThat(credentials.isServerToken(token)).isTrue();
    assertThat(credentials.isServerToken(null)).isFalse();
    assertThat(credentials.isServerToken("")).isFalse();
    assertThat(credentials.isServerToken(token.substring(1))).isFalse();
    assertThat(credentials.isServerToken(token + "x")).isFalse();
    char last = token.charAt(token.length() - 1);
    String oneCharOff = token.substring(0, token.length() - 1) + (last == 'A' ? 'B' : 'A');
    assertThat(credentials.isServerToken(oneCharOff)).isFalse();
  }

  @Test
  void aLaunchCodeOpensOneSessionOnce() {
    String code = credentials.issueLaunchCode();
    assertThat(code).hasSize(22);

    Optional<String> session = credentials.redeemLaunchCode(code);
    assertThat(session).isPresent();
    assertThat(credentials.redeemLaunchCode(code)).as("a code is single use").isEmpty();

    assertThat(credentials.session(session.get()))
        .hasValueSatisfying(principal -> {
          assertThat(principal.kind()).isEqualTo(ApiPrincipal.Kind.SESSION);
          // The key names the session for rate limits and logs without revealing it.
          assertThat(principal.key()).startsWith("session:").doesNotContain(session.get());
        });
  }

  @Test
  void aLaunchCodeExpiresAfterItsTimeToLive() {
    String code = credentials.issueLaunchCode();
    clock.advance(ApiCredentials.LAUNCH_CODE_TTL);
    assertThat(credentials.redeemLaunchCode(code)).isEmpty();

    String fresh = credentials.issueLaunchCode();
    clock.advance(ApiCredentials.LAUNCH_CODE_TTL.minusSeconds(1));
    assertThat(credentials.redeemLaunchCode(fresh)).isPresent();
  }

  @Test
  void unknownCodesAndCookiesGiveNothing() {
    assertThat(credentials.redeemLaunchCode(null)).isEmpty();
    assertThat(credentials.redeemLaunchCode("AAAAAAAAAAAAAAAAAAAAAA")).isEmpty();
    assertThat(credentials.session(null)).isEmpty();
    assertThat(credentials.session("")).isEmpty();
    assertThat(credentials.session(credentials.serverToken()))
        .as("the bearer token is not a session")
        .isEmpty();
  }

  @Test
  void endingASessionRevokesItsCookie() {
    String session = credentials.redeemLaunchCode(credentials.issueLaunchCode()).orElseThrow();
    credentials.endSession(session);
    assertThat(credentials.session(session)).isEmpty();
    assertThat(credentials.openSessions()).isZero();
    credentials.endSession(null);
  }

  @Test
  void pendingCodesAreBoundedAndTheOldestGoesFirst() {
    List<String> codes = new ArrayList<>();
    for (int i = 0; i <= ApiCredentials.MAX_PENDING_CODES; i++) {
      codes.add(credentials.issueLaunchCode());
    }
    assertThat(credentials.redeemLaunchCode(codes.getFirst())).isEmpty();
    assertThat(credentials.redeemLaunchCode(codes.getLast())).isPresent();
  }

  @Test
  void sessionsAreBoundedAndTheOldestGoesFirst() {
    List<String> sessions = new ArrayList<>();
    for (int i = 0; i <= ApiCredentials.MAX_SESSIONS; i++) {
      sessions.add(credentials.redeemLaunchCode(credentials.issueLaunchCode()).orElseThrow());
    }
    assertThat(credentials.openSessions()).isEqualTo(ApiCredentials.MAX_SESSIONS);
    assertThat(credentials.session(sessions.getFirst())).isEmpty();
    assertThat(credentials.session(sessions.getLast())).isPresent();
  }

  /** A clock the test moves by hand. */
  static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
