package io.github.brunocorreiadev.docgen.desktop.ui;

import io.github.brunocorreiadev.docgen.backend.tasks.BackgroundTaskExecutor;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Runs work off the JavaFX thread and hands the result back to it.
 *
 * <p>Views call {@link #run} instead of doing I/O themselves; the {@code uiExecutor} is {@code
 * Platform::runLater} in the application and a direct executor in tests.
 */
public final class UiTaskRunner {

  private final BackgroundTaskExecutor background;
  private final Executor uiExecutor;

  public UiTaskRunner(BackgroundTaskExecutor background, Executor uiExecutor) {
    this.background = Objects.requireNonNull(background, "background");
    this.uiExecutor = Objects.requireNonNull(uiExecutor, "uiExecutor");
  }

  /**
   * Runs {@code work} on a background thread, then exactly one of {@code onSuccess} or {@code
   * onFailure} on the UI executor.
   */
  public <T> CompletableFuture<Void> run(
      Callable<T> work, Consumer<? super T> onSuccess, Consumer<Throwable> onFailure) {
    Objects.requireNonNull(onSuccess, "onSuccess");
    Objects.requireNonNull(onFailure, "onFailure");
    CompletableFuture<T> task;
    try {
      task = background.submit(work);
    } catch (RuntimeException rejected) {
      task = CompletableFuture.failedFuture(rejected);
    }
    return task.handleAsync(
        (result, error) -> {
          if (error == null) {
            onSuccess.accept(result);
          } else {
            onFailure.accept(unwrap(error));
          }
          return null;
        },
        uiExecutor);
  }

  private static Throwable unwrap(Throwable error) {
    return error instanceof CompletionException && error.getCause() != null
        ? error.getCause()
        : error;
  }
}
