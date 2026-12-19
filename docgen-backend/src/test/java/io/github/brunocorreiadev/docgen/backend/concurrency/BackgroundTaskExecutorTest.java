package io.github.brunocorreiadev.docgen.backend.concurrency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class BackgroundTaskExecutorTest {

  @Test
  void runsTaskOnNamedVirtualThread() throws Exception {
    try (BackgroundTaskExecutor executor = new BackgroundTaskExecutor()) {
      CompletableFuture<Thread> future = executor.submit(Thread::currentThread);

      Thread thread = future.get(5, TimeUnit.SECONDS);
      assertThat(thread.isVirtual()).isTrue();
      assertThat(thread.getName()).startsWith(BackgroundTaskExecutor.THREAD_NAME_PREFIX);
      assertThat(thread).isNotSameAs(Thread.currentThread());
    }
  }

  @Test
  void propagatesCheckedFailure() {
    try (BackgroundTaskExecutor executor = new BackgroundTaskExecutor()) {
      CompletableFuture<Object> future =
          executor.submit(() -> {
            throw new IOException("disk unavailable");
          });

      assertThatThrownBy(() -> future.get(5, TimeUnit.SECONDS))
          .isInstanceOf(ExecutionException.class)
          .hasCauseInstanceOf(IOException.class)
          .hasRootCauseMessage("disk unavailable");
    }
  }

  @Test
  void rejectsNewTasksAfterClose() {
    BackgroundTaskExecutor executor = new BackgroundTaskExecutor();
    executor.close();

    assertThat(executor.isShutdown()).isTrue();
    assertThatThrownBy(() -> executor.submit(() -> 1))
        .isInstanceOf(RejectedExecutionException.class);
  }
}
