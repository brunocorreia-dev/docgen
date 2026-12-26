package parking;

import java.time.LocalDateTime;

class TicketTest {

  void testATicketSaysWhatToPay() {
    LocalDateTime arrival = LocalDateTime.of(2026, 5, 4, 8, 0);
    Expect.equal("24.00", new Ticket("ABC-1234", arrival).price(arrival.plusHours(12)));
  }
}
