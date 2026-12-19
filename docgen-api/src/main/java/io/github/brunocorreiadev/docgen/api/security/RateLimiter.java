package io.github.brunocorreiadev.docgen.api.security;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Token bucket per client (api-conventions, section 7): {@value #RATE_PER_SECOND} requests per
 * second with bursts of up to {@value #BURST}.
 *
 * <p>The server is local and single-user, so the limit is not about fairness: it keeps a runaway
 * script or a buggy polling loop in the GUI from starving the Core, and it slows down guessing at
 * the routes that need no authentication. The number of buckets is bounded: keys are the CLI token,
 * a few GUI sessions and the anonymous bucket.
 */
final class RateLimiter {

  static final int RATE_PER_SECOND = 20;
  static final int BURST = 40;

  private static final long NANOS_PER_TOKEN = 1_000_000_000L / RATE_PER_SECOND;
  static final int MAX_BUCKETS = 64;

  private final LongSupplier nanoTime;
  private final Map<String, Bucket> buckets =
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bucket> eldest) {
          return size() > MAX_BUCKETS;
        }
      };

  RateLimiter(LongSupplier nanoTime) {
    this.nanoTime = nanoTime;
  }

  /** Takes one token from {@code key}'s bucket; {@code false} when the bucket is empty. */
  synchronized boolean tryAcquire(String key) {
    long now = nanoTime.getAsLong();
    Bucket bucket = buckets.computeIfAbsent(key, ignored -> new Bucket(BURST, now));
    long refill = (now - bucket.updatedAt) / NANOS_PER_TOKEN;
    if (refill > 0) {
      bucket.tokens = (int) Math.min(BURST, bucket.tokens + refill);
      bucket.updatedAt += refill * NANOS_PER_TOKEN;
    }
    if (bucket.tokens == 0) {
      return false;
    }
    bucket.tokens--;
    return true;
  }

  private static final class Bucket {
    private int tokens;
    private long updatedAt;

    private Bucket(int tokens, long updatedAt) {
      this.tokens = tokens;
      this.updatedAt = updatedAt;
    }
  }
}
