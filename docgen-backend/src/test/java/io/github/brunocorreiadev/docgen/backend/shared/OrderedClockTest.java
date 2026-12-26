package io.github.brunocorreiadev.docgen.backend.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The clock of the application, over system clocks that stop, jump and go back. */
class OrderedClockTest {

  private static final Instant NOON = Instant.parse("2026-12-24T12:00:00Z");

  private final AtomicReference<Instant> system = new AtomicReference<>(NOON);
  private final Clock clock =
      new OrderedClock(((InstantSource) system::get).withZone(ZoneOffset.UTC));

  @Test
  void theClockOfTheApplicationNeverRepeatsAnInstant() {
    Clock application = new ClockConfiguration().clock();

    // Read without a pause: many readings fit in the smallest time that the database stores.
    List<Instant> read = Stream.generate(application::instant).limit(50_000).toList();

    assertThat(read).isSorted().doesNotHaveDuplicates();
    assertThat(Duration.between(read.getLast(), Instant.now()).abs())
        .isLessThan(Duration.ofSeconds(5));
  }

  @Test
  void readingsWithinOneTickOfTheSystemAreTheNextInstants() {
    assertThat(Stream.generate(clock::instant).limit(3))
        .containsExactly(NOON, NOON.plusNanos(1_000), NOON.plusNanos(2_000));
  }

  @Test
  void aSystemThatMovesIsFollowedInTheUnitTheDatabaseStores() {
    assertThat(clock.instant()).isEqualTo(NOON);

    system.set(NOON.plusNanos(16_123_456));

    assertThat(clock.instant()).isEqualTo(NOON.plusNanos(16_123_000));
  }

  @Test
  void aSmallCorrectionOfTheSystemDoesNotChangeTheOrder() {
    system.set(NOON.plusMillis(700));
    Instant before = clock.instant();

    system.set(NOON);

    assertThat(clock.instant()).isEqualTo(before.plusNanos(1_000));
    system.set(NOON.plusMillis(701));
    assertThat(clock.instant()).isEqualTo(NOON.plusMillis(701));
  }

  @Test
  void aSystemThatIsSetBackIsFollowed() {
    clock.instant();

    system.set(NOON.minusSeconds(3_600));

    assertThat(clock.instant()).isEqualTo(NOON.minusSeconds(3_600));
    assertThat(clock.instant()).isEqualTo(NOON.minusSeconds(3_600).plusNanos(1_000));
  }

  @Test
  void twoThreadsNeverGetTheSameInstant() {
    List<Instant> read =
        IntStream.range(0, 40_000).parallel().mapToObj(reading -> clock.instant()).toList();

    assertThat(read).hasSize(40_000).doesNotHaveDuplicates();
  }

  @Test
  void anotherZoneIsTheSameClock() {
    Clock elsewhere = clock.withZone(ZoneId.of("America/Sao_Paulo"));

    assertThat(elsewhere.getZone()).isEqualTo(ZoneId.of("America/Sao_Paulo"));
    assertThat(List.of(clock.instant(), elsewhere.instant(), clock.instant()))
        .isSorted()
        .doesNotHaveDuplicates();
  }
}
