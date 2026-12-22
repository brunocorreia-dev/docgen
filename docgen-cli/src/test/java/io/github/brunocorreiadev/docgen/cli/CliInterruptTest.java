package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Ctrl+C without a real signal: the test calls {@link CliContext#interrupt} on another thread, as
 * the JVM's shutdown hook does. {@code DocGenCliProcessTest} sends the real signal.
 */
class CliInterruptTest {

  private static final Duration GRACE = Duration.ofSeconds(10);

  @TempDir Path workingDirectory;

  private final StringWriter err = new StringWriter();
  private final FakeCore core = new FakeCore();

  private CliContext context() {
    return new CliRunner(workingDirectory)
        .core(dataDirectory -> core)
        .context(new PrintWriter(new StringWriter()), new PrintWriter(err));
  }

  @Test
  void aHookAfterANormalEndDoesNothing() {
    CliContext context = context();
    AtomicInteger cancels = new AtomicInteger();
    context.onInterrupt(cancels::incrementAndGet);
    context.close();
    context.finish();

    context.interrupt(GRACE);

    assertThat(context.interrupted()).isFalse();
    assertThat(cancels).hasValue(0);
    assertThat(err.toString()).isEmpty();
  }

  @Test
  void ctrlCRunsTheRegisteredStepAndWaitsForTheCommandToEnd() throws Exception {
    CliContext context = context();
    CountDownLatch cancelled = new CountDownLatch(1);
    context.onInterrupt(cancelled::countDown);

    CompletableFuture<Void> hook = CompletableFuture.runAsync(() -> context.interrupt(GRACE));
    // The command sees its step cancelled, reports it and ends, as AnalyzeCommand does.
    assertThat(cancelled.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(hook).isNotDone();
    context.reportCancelled();
    context.close();
    context.finish();

    hook.get(5, TimeUnit.SECONDS);
    assertThat(err.toString()).contains("Cancelling...").containsOnlyOnce("cancelled");
  }

  @Test
  void aStepRegisteredAfterCtrlCIsCancelledAtOnceAndOnlyOnce() {
    CliContext context = context();
    CompletableFuture.runAsync(() -> context.interrupt(GRACE));
    await(context::interrupted);
    AtomicInteger cancels = new AtomicInteger();

    try (CliContext.Registration registration = context.onInterrupt(cancels::incrementAndGet)) {
      assertThat(cancels).hasValue(1);
    } finally {
      context.finish();
    }
  }

  @Test
  void aStepThatEndedBeforeCtrlCIsNotCancelled() throws Exception {
    CliContext context = context();
    AtomicInteger cancels = new AtomicInteger();
    context.onInterrupt(cancels::incrementAndGet).close();

    CompletableFuture<Void> hook = CompletableFuture.runAsync(() -> context.interrupt(GRACE));
    await(context::interrupted);
    context.finish();
    hook.get(5, TimeUnit.SECONDS);

    assertThat(cancels).hasValue(0);
  }

  @Test
  void aStuckCommandHasItsCoreClosedAndTheCancellationReported() {
    CliContext context = context();
    context.core();

    // Nobody calls finish(): the command is stuck in a step that cannot be cancelled.
    context.interrupt(Duration.ofMillis(100));

    assertThat(core.closed).isEqualTo(1);
    assertThat(err.toString()).contains("error: The operation was cancelled.");
    // The command may still fail later because its Core is gone; it reports nothing more.
    context.reportCancelled();
    assertThat(err.toString()).containsOnlyOnce("cancelled");
  }

  @Test
  void ctrlCAtAQuestionEndsAtOnceAndIsNotAnAnswer() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch released = new CountDownLatch(1);
    CliContext context =
        new CliRunner(workingDirectory)
            .core(dataDirectory -> core)
            .terminal(question -> {
              asked.countDown();
              try {
                released.await(); // The console: nothing but the person ends this read.
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
              return true;
            })
            .context(new PrintWriter(new StringWriter()), new PrintWriter(err));
    context.core();
    CompletableFuture<Boolean> answer = CompletableFuture.supplyAsync(() -> context.ask("Sure?"));
    assertThat(asked.await(5, TimeUnit.SECONDS)).isTrue();

    long start = System.nanoTime();
    context.interrupt(GRACE);

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(GRACE);
    assertThat(core.closed).isEqualTo(1);
    assertThat(err.toString()).contains("cancelled");
    released.countDown();
    assertThat(answer).failsWithin(Duration.ofSeconds(5));
  }

  @Test
  void noCoreIsOpenedAfterCtrlC() {
    AtomicInteger opened = new AtomicInteger();
    CliContext context =
        new CliRunner(workingDirectory)
            .core(dataDirectory -> {
              opened.incrementAndGet();
              return core;
            })
            .context(new PrintWriter(new StringWriter()), new PrintWriter(err));
    CompletableFuture.runAsync(() -> context.interrupt(GRACE));
    await(context::interrupted);

    try {
      assertThatThrownBy(context::core)
          .isInstanceOfSatisfying(
              CliException.class,
              e -> {
                assertThat(e.exitCode()).isEqualTo(ExitCodes.INTERRUPTED);
                assertThat(e.code()).isEqualTo("CANCELLED");
              });
      assertThat(opened).hasValue(0);
    } finally {
      context.finish();
    }
  }

  @Test
  void aCoreThatFinishesOpeningAfterCtrlCIsClosedAtOnce() {
    CliContext[] holder = new CliContext[1];
    CliContext context =
        new CliRunner(workingDirectory)
            .core(dataDirectory -> {
              // Spring is starting when the user presses Ctrl+C.
              CompletableFuture.runAsync(() -> holder[0].interrupt(GRACE));
              await(() -> holder[0].interrupted());
              return core;
            })
            .context(new PrintWriter(new StringWriter()), new PrintWriter(err));
    holder[0] = context;

    try {
      assertThatThrownBy(context::core).isInstanceOf(CliException.class);
      assertThat(core.closed).isEqualTo(1);
    } finally {
      context.finish();
    }
  }

  @Test
  void afterCtrlCEveryFailureOfTheCommandIsReportedAsTheCancellation() {
    CliRunner runner = new CliRunner(workingDirectory).core(dataDirectory -> core);
    StringWriter out = new StringWriter();
    CliContext context = runner.context(new PrintWriter(out), new PrintWriter(err));
    CompletableFuture.runAsync(() -> context.interrupt(GRACE));
    await(context::interrupted);

    // Any command that opens the Core fails now; "status" is one.
    int exitCode = Cli.run(context, "status");

    assertThat(exitCode).isEqualTo(ExitCodes.INTERRUPTED);
    assertThat(err.toString()).containsOnlyOnce("error: The operation was cancelled.");
    assertThat(err.toString()).doesNotContain("Unexpected error");
  }

  @Test
  void jsonOutputGetsTheCancellationAsAnErrorDocumentWithoutTheNotice() {
    CliContext context = context();
    new picocli.CommandLine(context.options()).parseArgs("-o", "json");

    context.interrupt(Duration.ofMillis(50));

    assertThat(err.toString())
        .doesNotContain("Cancelling")
        .contains("\"code\" : \"CANCELLED\"")
        .contains("\"exitCode\" : 130");
  }

  private static void await(java.util.function.BooleanSupplier condition) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("condition not met within 5 s");
      }
      Thread.onSpinWait();
    }
  }

  private static final class FakeCore implements CoreAccess {
    volatile int closed;

    @Override
    public <T> T service(Class<T> type) {
      throw new UnsupportedOperationException();
    }

    @Override
    public DataDirectory dataDirectory() {
      throw new UnsupportedOperationException();
    }

    @Override
    public void close() {
      closed++;
    }
  }
}
