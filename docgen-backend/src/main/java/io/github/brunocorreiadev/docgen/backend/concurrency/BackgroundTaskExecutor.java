package io.github.brunocorreiadev.docgen.backend.concurrency;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Runs blocking work (I/O, engine calls) off the UI thread, one virtual thread per task.
 *
 * <p>Closed with the Spring context: running tasks get a short grace period, then are interrupted.
 */
@Component
public class BackgroundTaskExecutor implements AutoCloseable {

  static final String THREAD_NAME_PREFIX = "docgen-task-";
  private static final long SHUTDOWN_GRACE_SECONDS = 5;
  private static final Logger log = LoggerFactory.getLogger(BackgroundTaskExecutor.class);

  private final ExecutorService executor =
      Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name(THREAD_NAME_PREFIX, 0).factory());

  /** Submits work and returns a future completed with its result or failure. */
  public <T> CompletableFuture<T> submit(Callable<T> task) {
    CompletableFuture<T> future = new CompletableFuture<>();
    executor.execute(() -> {
      try {
        future.complete(task.call());
      } catch (Throwable failure) {
        future.completeExceptionally(failure);
      }
    });
    return future;
  }

  public boolean isShutdown() {
    return executor.isShutdown();
  }

  @Override
  public void close() {
    executor.shutdown();
    try {
      if (!executor.awaitTermination(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS)) {
        log.warn("Background tasks still running after {} s; interrupting", SHUTDOWN_GRACE_SECONDS);
        executor.shutdownNow();
      }
    } catch (InterruptedException e) {
      executor.shutdownNow();
      Thread.currentThread().interrupt();
    }
  }
}
