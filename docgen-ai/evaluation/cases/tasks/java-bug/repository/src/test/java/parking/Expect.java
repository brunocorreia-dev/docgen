package parking;

import java.util.Objects;

/** The comparisons of the tests. */
final class Expect {

  static void equal(Object expected, Object actual) {
    if (!Objects.equals(expected, actual)) {
      throw new AssertionError("expected " + expected + " but was " + actual);
    }
  }

  private Expect() {}
}
