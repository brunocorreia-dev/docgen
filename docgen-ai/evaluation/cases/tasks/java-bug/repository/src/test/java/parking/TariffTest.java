package parking;

import java.time.Duration;

class TariffTest {

  void testAShortStayIsFree() {
    Expect.equal(0, Tariff.cents(Duration.ofMinutes(15)));
  }

  void testEachHourThatBeganIsPaid() {
    Expect.equal(600, Tariff.cents(Duration.ofMinutes(61)));
  }

  void testADayHasAMaximumPrice() {
    Expect.equal(2400, Tariff.cents(Duration.ofHours(10)));
  }

  void testTheHoursStartAgainAfterADay() {
    Expect.equal(3000, Tariff.cents(Duration.ofDays(1).plusMinutes(90)));
  }
}
