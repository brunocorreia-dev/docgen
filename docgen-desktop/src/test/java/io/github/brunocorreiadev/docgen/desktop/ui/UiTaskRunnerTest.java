package io.github.brunocorreiadev.docgen.desktop.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import java.io.IOException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class UiTaskRunnerTest {

  private final BackgroundTaskExecutor background = new BackgroundTaskExecutor();
  private final ExecutorService ui =
      Executors.newSingleThreadExecutor(r -> new Thread(r, "fake-ui"));
  private final UiTaskRunner runner = new UiTaskRunner(background, ui);

  @AfterEach
  void tearDown() {
    background.close();
    ui.shutdownNow();
  }

  @Test
  void runsWorkInTheBackgroundAndDeliversTheResultOnTheUiExecutor() throws Exception {
    AtomicReference<String> workThread = new AtomicReference<>();
    AtomicReference<String> callbackThread = new AtomicReference<>();
    AtomicReference<String> result = new AtomicReference<>();

    runner
        .run(
            () -> {
              workThread.set(Thread.currentThread().getName());
              return "done";
            },
            value -> {
              callbackThread.set(Thread.currentThread().getName());
              result.set(value);
            },
            error -> {})
        .get(5, TimeUnit.SECONDS);

    assertThat(workThread.get()).startsWith("docgen-task-");
    assertThat(callbackThread.get()).isEqualTo("fake-ui");
    assertThat(result.get()).isEqualTo("done");
  }

  @Test
  void deliversTheOriginalFailureOnTheUiExecutor() throws Exception {
    CopyOnWriteArrayList<Throwable> failures = new CopyOnWriteArrayList<>();
    AtomicReference<String> callbackThread = new AtomicReference<>();

    runner
        .run(
            () -> {
              throw new IOException("disk gone");
            },
            value -> {
              throw new AssertionError("success callback must not run");
            },
            error -> {
              callbackThread.set(Thread.currentThread().getName());
              failures.add(error);
            })
        .get(5, TimeUnit.SECONDS);

    assertThat(failures).singleElement().isInstanceOf(IOException.class);
    assertThat(callbackThread.get()).isEqualTo("fake-ui");
  }

  @Test
  void reportsRejectionAfterShutdownThroughTheFailureCallback() throws Exception {
    background.close();
    CopyOnWriteArrayList<Throwable> failures = new CopyOnWriteArrayList<>();

    runner.run(() -> "x", value -> {}, failures::add).get(5, TimeUnit.SECONDS);

    assertThat(failures).hasSize(1);
  }
}
