package io.github.brunocorreiadev.docgen.backend.concurrency;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Rejects blocking work on the user interface thread.
 *
 * <p>The backend does not depend on JavaFX (ADR 0002), so the desktop module registers how to
 * recognize its UI thread. Backend operations that perform I/O call {@link #requireNotUiThread}.
 */
public final class ThreadGuard {

  private static final BooleanSupplier NO_UI_THREAD = () -> false;

  private static volatile BooleanSupplier uiThreadDetector = NO_UI_THREAD;

  private ThreadGuard() {}

  /** Registers the predicate that tells whether the current thread is the UI thread. */
  public static void registerUiThreadDetector(BooleanSupplier detector) {
    uiThreadDetector = Objects.requireNonNull(detector, "detector");
  }

  /** Removes any registered detector. Intended for tests and shutdown. */
  public static void clearUiThreadDetector() {
    uiThreadDetector = NO_UI_THREAD;
  }

  /**
   * Throws if called on the UI thread.
   *
   * @param operation short description used in the error message
   * @throws IllegalStateException when the current thread is the UI thread
   */
  public static void requireNotUiThread(String operation) {
    if (uiThreadDetector.getAsBoolean()) {
      throw new IllegalStateException(
          "Blocking operation '" + operation + "' must not run on the UI thread");
    }
  }
}
