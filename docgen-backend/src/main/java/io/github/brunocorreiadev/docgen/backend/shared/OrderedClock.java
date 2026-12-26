package io.github.brunocorreiadev.docgen.backend.shared;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A clock that never gives the same instant twice: what happened first has the earlier one, unless
 * somebody sets the time of the system back.
 *
 * <p>Records are read back in the order of their instants. On Windows the clock of the JDK only
 * moves with the timer of the system, every millisecond or more (JDK-8180466). Two records made
 * within one tick had the same instant, and came back in any order. The second one now gets the
 * next instant that the database can tell apart, so the clock is ahead of the system by a
 * microsecond for each reading in the tick, and only until the system moves.
 */
public final class OrderedClock extends Clock {

  /** The precision that the database stores ({@code TIMESTAMP(6)}). */
  private static final Duration UNIT = Duration.ofNanos(1_000);

  /**
   * How far the system may go back and still be ignored. It corrects itself by less than this;
   * going back by more is somebody setting the time, and that is followed.
   */
  private static final Duration CORRECTION = Duration.ofSeconds(1);

  private final Clock system;
  private final AtomicReference<Instant> last;

  public OrderedClock(Clock system) {
    this(Clock.tick(system, UNIT), new AtomicReference<>(Instant.MIN));
  }

  private OrderedClock(Clock system, AtomicReference<Instant> last) {
    this.system = system;
    this.last = last;
  }

  @Override
  public Instant instant() {
    return last.updateAndGet(before -> next(before, system.instant()));
  }

  private static Instant next(Instant before, Instant now) {
    boolean follow = now.isAfter(before) || now.isBefore(before.minus(CORRECTION));
    return follow ? now : before.plus(UNIT);
  }

  @Override
  public ZoneId getZone() {
    return system.getZone();
  }

  /** The same clock, seen from another zone: the two never give the same instant either. */
  @Override
  public Clock withZone(ZoneId zone) {
    return new OrderedClock(system.withZone(zone), last);
  }
}
