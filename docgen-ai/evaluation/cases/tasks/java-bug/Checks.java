import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;
import parking.Tariff;
import parking.Ticket;

/** Hidden checks: one method for each, which returns what it observed. */
final class Checks {

  private static final int DAY = 24 * 60;

  private static List<Integer> cents(int... minutes) {
    return IntStream.of(minutes)
        .mapToObj(stay -> Tariff.cents(Duration.ofMinutes(stay)))
        .toList();
  }

  static Object free() {
    return cents(0, 15);
  }

  static Object just_after_the_free_time() {
    return cents(16).getFirst();
  }

  static Object exact_hours() {
    return cents(60, 120, 180);
  }

  static Object a_minute_into_the_next_hour() {
    return cents(61, 121);
  }

  static Object the_most_of_a_day() {
    return cents(8 * 60, 8 * 60 + 1, DAY - 1);
  }

  static Object exact_days() {
    return cents(DAY, 2 * DAY);
  }

  static Object a_day_and_more() {
    return cents(DAY + 1, DAY + 60, DAY + 61);
  }

  static Object in_the_ticket() {
    LocalDateTime arrival = LocalDateTime.of(2026, 3, 20, 9, 30);
    return new Ticket("ABC-1234", arrival).price(arrival.plusHours(1));
  }

  private Checks() {}
}
