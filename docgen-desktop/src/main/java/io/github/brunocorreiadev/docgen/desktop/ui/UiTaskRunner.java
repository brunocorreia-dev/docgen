package io.github.brunocorreiadev.docgen.desktop.ui;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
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

  /**
   * Runs {@code onSuccess} or {@code onFailure} on the UI executor once {@code future} completes,
   * for work that was already started elsewhere (an AI operation in its lane, for example).
   */
  public <T> CompletableFuture<Void> await(
      CompletableFuture<T> future, Consumer<? super T> onSuccess, Consumer<Throwable> onFailure) {
    Objects.requireNonNull(future, "future");
    Objects.requireNonNull(onSuccess, "onSuccess");
    Objects.requireNonNull(onFailure, "onFailure");
    return future.handleAsync(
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

  /** Hands {@code action} to the UI thread; for events that arrive on backend threads. */
  public void onUi(Runnable action) {
    uiExecutor.execute(Objects.requireNonNull(action, "action"));
  }

  private static Throwable unwrap(Throwable error) {
    return (error instanceof CompletionException || error instanceof ExecutionException)
            && error.getCause() != null
        ? error.getCause()
        : error;
  }
}
