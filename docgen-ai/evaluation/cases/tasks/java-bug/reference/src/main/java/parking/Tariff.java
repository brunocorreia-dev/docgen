package parking;

import java.time.Duration;

/** What a stay in the car park costs, in cents. */
public final class Tariff {

  private static final Duration FREE = Duration.ofMinutes(15);
  private static final int HOUR = 300;
  private static final int DAY = 2400;

  /**
   * A stay of up to 15 minutes is free. A longer one pays in full each hour that began, up to the
   * price of a day. After a whole day the count of the hours starts again.
   */
  public static int cents(Duration stay) {
    if (stay.compareTo(FREE) <= 0) {
      return 0;
    }
    int days = (int) stay.toDays();
    Duration rest = stay.minusDays(days);
    int hours = (int) rest.toHours();
    if (rest.compareTo(Duration.ofHours(hours)) > 0) {
      hours++;
    }
    return days * DAY + Math.min(hours * HOUR, DAY);
  }

  private Tariff() {}
}
