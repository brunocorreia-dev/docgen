package io.github.brunocorreiadev.docgen.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

  private long nanos = 1_000_000_000L;
  private final RateLimiter limiter = new RateLimiter(() -> nanos);

  @Test
  void aBurstIsAllowedThenRequestsAreRefused() {
    for (int i = 0; i < RateLimiter.BURST; i++) {
      assertThat(limiter.tryAcquire("token")).as("request %d", i).isTrue();
    }
    assertThat(limiter.tryAcquire("token")).isFalse();
  }

  @Test
  void theBucketRefillsAtTheSteadyRate() {
    drain("token");
    nanos += TimeUnit.MILLISECONDS.toNanos(1000 / RateLimiter.RATE_PER_SECOND);
    assertThat(limiter.tryAcquire("token")).isTrue();
    assertThat(limiter.tryAcquire("token")).isFalse();

    // A long pause never stores more than the burst.
    nanos += TimeUnit.HOURS.toNanos(1);
    for (int i = 0; i < RateLimiter.BURST; i++) {
      assertThat(limiter.tryAcquire("token")).isTrue();
    }
    assertThat(limiter.tryAcquire("token")).isFalse();
  }

  @Test
  void eachPrincipalHasItsOwnBucket() {
    drain("session:a");
    assertThat(limiter.tryAcquire("session:a")).isFalse();
    assertThat(limiter.tryAcquire("session:b")).isTrue();
  }

  @Test
  void bucketsAreBounded() {
    drain("first");
    for (int i = 0; i < RateLimiter.MAX_BUCKETS; i++) {
      limiter.tryAcquire("key-" + i);
    }
    // The oldest bucket was dropped, so its key starts over with a full burst.
    assertThat(limiter.tryAcquire("first")).isTrue();
  }

  private void drain(String key) {
    while (limiter.tryAcquire(key)) {
      // Spend the whole burst.
    }
  }
}
