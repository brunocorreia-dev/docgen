package io.github.brunocorreiadev.docgen.desktop.support;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;

/**
 * Base of the view model tests: a real background executor, a direct "UI" executor and English
 * texts. Callbacks then run on the background thread, which the view models allow because they have
 * no thread checks of their own.
 *
 * <p>Like the JavaFX thread, the "UI" executor runs one callback at a time: a view model may check
 * its state and then change it, and no other callback can run in between.
 */
public abstract class ViewModelTestSupport {

  private final Object uiThread = new Object();

  protected final BackgroundTaskExecutor background = new BackgroundTaskExecutor();
  protected final UiTaskRunner runner =
      new UiTaskRunner(
          background,
          action -> {
            synchronized (uiThread) {
              action.run();
            }
          });
  protected final Messages messages = Messages.forLocale(Locale.ENGLISH);
  protected final ShellViewModel shell = new ShellViewModel("test", Path.of("/data"));

  @AfterEach
  void closeExecutor() {
    background.close();
  }

  protected static ProjectInfo project(String name) {
    Instant now = Instant.parse("2026-12-11T00:00:00Z");
    return new ProjectInfo(UUID.randomUUID(), name, Path.of("/repos", name), false, now, now);
  }

  /**
   * Waits until {@code condition} holds, for work that chains further background calls.
   *
   * <p>The condition is checked while holding the test UI thread, as a real UI would read the
   * properties: never in the middle of a UI action. Otherwise a test could see the first property
   * an action sets and assert on the next one before the action sets it. An exception from the
   * condition still means "not yet"; the last one is the cause if time runs out.
   */
  protected void eventually(BooleanSupplier condition) {
    long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    RuntimeException last = null;
    while (true) {
      try {
        boolean met;
        synchronized (uiThread) {
          met = condition.getAsBoolean();
        }
        if (met) {
          return;
        }
        last = null;
      } catch (RuntimeException e) {
        last = e;
      }
      if (System.nanoTime() > deadline) {
        throw new AssertionError("condition not met within 5 seconds", last);
      }
      Thread.onSpinWait();
    }
  }
}
