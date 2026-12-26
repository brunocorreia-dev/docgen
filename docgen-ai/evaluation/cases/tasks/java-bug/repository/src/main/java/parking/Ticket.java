package parking;

import java.time.Duration;
import java.time.LocalDateTime;

/** What a driver takes at the entrance. */
public record Ticket(String plate, LocalDateTime arrival) {

  /** What to pay for leaving now, as it is on the display. */
  public String price(LocalDateTime now) {
    int cents = Tariff.cents(Duration.between(arrival, now));
    return "%d.%02d".formatted(cents / 100, cents % 100);
  }
}
