package io.github.brunocorreiadev.docgen.desktop.support;

import io.github.brunocorreiadev.docgen.backend.tasks.BackgroundTaskExecutor;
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
 */
public abstract class ViewModelTestSupport {

  protected final BackgroundTaskExecutor background = new BackgroundTaskExecutor();
  protected final UiTaskRunner runner = new UiTaskRunner(background, Runnable::run);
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

  /** Waits until {@code condition} holds, for work that chains further background calls. */
  protected static void eventually(BooleanSupplier condition) {
    long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("condition not met within 5 seconds");
      }
      Thread.onSpinWait();
    }
  }
}
