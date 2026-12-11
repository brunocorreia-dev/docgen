package io.github.brunocorreiadev.docgen.desktop.ui;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Tells the latest of a kind of background load apart from older ones still running.
 *
 * <p>Loads run in the background and may end out of order. A view that shows only the answer of its
 * latest load cannot have a slow, older answer replace a newer one: for example the list read
 * before an operation ended, arriving after the list read once it ended.
 */
public final class Latest {

  private final AtomicLong started = new AtomicLong();

  /** Marks the start of a load, which makes every load started before it out of date. */
  public long start() {
    return started.incrementAndGet();
  }

  /** Whether no load started after the one that {@link #start()} gave {@code load}. */
  public boolean isLatest(long load) {
    return started.get() == load;
  }
}
