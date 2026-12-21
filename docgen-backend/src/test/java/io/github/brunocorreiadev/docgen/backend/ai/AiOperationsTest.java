package io.github.brunocorreiadev.docgen.backend.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.EchoRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** One inference at a time, a visible queue, and cancellation (D-24, EP04-T07). */
class AiOperationsTest {

  @TempDir Path temp;

  private static <T> T await(AiTicket<T> ticket) {
    return ticket.result().orTimeout(30, TimeUnit.SECONDS).join();
  }

  private static Throwable failureOf(AiTicket<?> ticket) {
    try {
      await(ticket);
    } catch (CompletionException e) {
      return e.getCause();
    }
    throw new AssertionError("operation did not fail");
  }

  @Test
  void runsOneAtATimeInOrderAndCancelsAQueuedOperation() throws Exception {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      AiOperations ai = backend.bean(AiOperations.class);
      OperationService operations = backend.bean(OperationService.class);
      CountDownLatch release = new CountDownLatch(1);
      CountDownLatch firstRunning = new CountDownLatch(1);
      AtomicInteger concurrent = new AtomicInteger();
      AtomicInteger maxConcurrent = new AtomicInteger();

      EngineCall<String> blocking =
          (client, id, events) -> {
            maxConcurrent.accumulateAndGet(concurrent.incrementAndGet(), Math::max);
            firstRunning.countDown();
            try {
              release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            concurrent.decrementAndGet();
            return "first";
          };
      EngineCall<String> quick =
          (client, id, events) -> {
            maxConcurrent.accumulateAndGet(concurrent.incrementAndGet(), Math::max);
            concurrent.decrementAndGet();
            return "third";
          };

      AiTicket<String> first = ai.submit(Lane.INFERENCE, null, "TEST", null, null, blocking, null);
      AiTicket<String> second = ai.submit(Lane.INFERENCE, null, "TEST", null, null, quick, null);
      AiTicket<String> third = ai.submit(Lane.INFERENCE, null, "TEST", null, null, quick, null);
      assertThat(firstRunning.await(10, TimeUnit.SECONDS)).isTrue();

      assertThat(ai.queue(Lane.INFERENCE))
          .extracting(QueuedOperation::operationId, QueuedOperation::running)
          .containsExactly(
              org.assertj.core.groups.Tuple.tuple(first.operationId(), true),
              org.assertj.core.groups.Tuple.tuple(second.operationId(), false),
              org.assertj.core.groups.Tuple.tuple(third.operationId(), false));
      assertThat(operations.get(second.operationId()).state()).isEqualTo(OperationState.PENDING);

      assertThat(ai.cancel(second.operationId())).isTrue();
      assertThat(failureOf(second))
          .isInstanceOfSatisfying(
              EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CANCELLED));
      assertThat(operations.get(second.operationId()).state()).isEqualTo(OperationState.CANCELLED);

      release.countDown();
      assertThat(await(first)).isEqualTo("first");
      assertThat(await(third)).isEqualTo("third");
      assertThat(maxConcurrent.get()).isEqualTo(1);
      assertThat(operations.get(first.operationId()).state()).isEqualTo(OperationState.SUCCEEDED);
      assertThat(ai.queue(Lane.INFERENCE)).isEmpty();
      assertThat(ai.cancel(first.operationId())).isFalse();
    }
  }

  @Test
  void cancelsARunningOperationInTheEngine() throws Exception {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      AiOperations ai = backend.bean(AiOperations.class);
      CountDownLatch streaming = new CountDownLatch(1);
      AiTicket<Object> slow =
          ai.submit(
              Lane.INFERENCE,
              null,
              "TEST",
              null,
              null,
              (client, id, events) ->
                  client.echo(new EchoRequest(id, "a long text to stream slowly", 500), events),
              event -> streaming.countDown());
      assertThat(streaming.await(10, TimeUnit.SECONDS)).isTrue();

      assertThat(ai.cancel(slow.operationId())).isTrue();

      assertThat(failureOf(slow))
          .isInstanceOfSatisfying(
              EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CANCELLED));
      assertThat(backend.bean(OperationService.class).get(slow.operationId()).state())
          .isEqualTo(OperationState.CANCELLED);
    }
  }

  @Test
  void withoutTheEngineTheOperationFailsAsUnavailable() throws IOException {
    try (BackendContext backend =
        BackendContext.start(
            temp.resolve("data"),
            "--docgen.engine.command=" + temp.resolve("missing"),
            "--docgen.engine.autostart=false")) {
      AiOperations ai = backend.bean(AiOperations.class);

      AiTicket<String> ticket =
          ai.submit(Lane.INFERENCE, null, "TEST", null, null, (client, id, events) -> "x", null);

      assertThat(failureOf(ticket)).isInstanceOf(EngineUnavailableException.class);
      assertThat(backend.bean(OperationService.class).get(ticket.operationId()))
          .satisfies(operation -> {
            assertThat(operation.state()).isEqualTo(OperationState.FAILED);
            assertThat(operation.errorCode()).isEqualTo("ENGINE_UNAVAILABLE");
          });
    }
  }

  @Test
  void aFailureInsideDocGenIsRecorded() throws IOException {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      AiOperations ai = backend.bean(AiOperations.class);

      AiTicket<String> ticket =
          ai.submit(
              Lane.DOWNLOAD,
              null,
              "TEST",
              null,
              null,
              (client, id, events) -> {
                throw new IllegalStateException("boom");
              },
              null);

      assertThat(failureOf(ticket)).isInstanceOf(IllegalStateException.class);
      assertThat(backend.bean(OperationService.class).get(ticket.operationId()).errorCode())
          .isEqualTo(AiOperations.INTERNAL_ERROR);
    }
  }

  @Test
  void lanesRunIndependently() throws Exception {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      AiOperations ai = backend.bean(AiOperations.class);
      CountDownLatch release = new CountDownLatch(1);
      AiTicket<String> download =
          ai.submit(
              Lane.DOWNLOAD,
              null,
              "TEST",
              null,
              null,
              (client, id, events) -> {
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                return "download";
              },
              null);

      AiTicket<String> inference =
          ai.submit(Lane.INFERENCE, null, "TEST", null, null, (c, id, e) -> "inference", null);

      assertThat(inference.result().get(Duration.ofSeconds(10).toMillis(), TimeUnit.MILLISECONDS))
          .isEqualTo("inference");
      release.countDown();
      assertThat(await(download)).isEqualTo("download");
    }
  }

  @Test
  void closingCancelsWhatWaitsAndLetsTheRunningOperationRecordItsEnd() throws Exception {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      AiOperations ai = backend.bean(AiOperations.class);
      OperationService operations = backend.bean(OperationService.class);
      CountDownLatch running = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      EngineCall<String> blocking =
          (client, id, events) -> {
            running.countDown();
            try {
              release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            return "done";
          };
      AiTicket<String> first = ai.submit(Lane.INFERENCE, null, "TEST", null, null, blocking, null);
      AiTicket<String> waiting =
          ai.submit(Lane.INFERENCE, null, "TEST", null, null, (c, id, e) -> "never", null);
      assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();

      Thread closing = Thread.ofPlatform().start(ai::close);

      assertThat(failureOf(waiting))
          .isInstanceOfSatisfying(
              EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CANCELLED));
      assertThat(operations.get(waiting.operationId()).state()).isEqualTo(OperationState.CANCELLED);
      assertThatThrownBy(() -> ai.submit(Lane.INFERENCE, null, "TEST", null, null, blocking, null))
          .isInstanceOf(IllegalStateException.class);

      release.countDown();
      closing.join(10_000);
      assertThat(closing.isAlive()).isFalse();
      // The engine was asked to stop it: the end is recorded as a cancellation.
      assertThat(failureOf(first))
          .isInstanceOfSatisfying(
              EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CANCELLED));
      assertThat(operations.get(first.operationId()).state()).isEqualTo(OperationState.CANCELLED);
      assertThat(ai.queue(Lane.INFERENCE)).isEmpty();
    }
  }

  @Test
  void anOperationThatEndsWhileTheLaneClosesIsStillCancelled() throws Exception {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      AiOperations ai = backend.bean(AiOperations.class);
      OperationService operations = backend.bean(OperationService.class);
      CountDownLatch running = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      EngineCall<String> blocking =
          (client, id, events) -> {
            running.countDown();
            try {
              release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            return "done";
          };
      AiTicket<String> first = ai.submit(Lane.INFERENCE, null, "TEST", null, null, blocking, null);
      AiTicket<String> waiting =
          ai.submit(Lane.INFERENCE, null, "TEST", null, null, (c, id, e) -> "never", null);
      assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
      // Runs inside close(), as soon as it cancels the queue: the first operation ends right there.
      waiting
          .result()
          .whenComplete((value, failure) -> {
            release.countDown();
            first.result().handle((v, e) -> v).orTimeout(10, TimeUnit.SECONDS).join();
          });

      ai.close();

      assertThat(failureOf(first))
          .isInstanceOfSatisfying(
              EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CANCELLED));
      assertThat(operations.get(first.operationId()).state()).isEqualTo(OperationState.CANCELLED);
    }
  }

  @Test
  void queueIsClearedBeforeTheTicketCompletes() throws Exception {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      AiOperations ai = backend.bean(AiOperations.class);
      CountDownLatch running = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);

      AiTicket<String> ticket =
          ai.submit(
              Lane.INFERENCE,
              null,
              "TEST",
              null,
              null,
              (client, id, events) -> {
                running.countDown();
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                return "done";
              },
              null);
      assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
      // Registered while the job is still running, so it runs right after the future completes:
      // the first moment a caller of result() could look at the queue.
      CompletableFuture<List<QueuedOperation>> queueOnComplete =
          ticket.result().handle((value, failure) -> ai.queue(Lane.INFERENCE));
      release.countDown();

      assertThat(await(ticket)).isEqualTo("done");
      // Wait for the callback itself: the lane thread and a thread waiting in join() share the
      // future's callbacks, so join() can return while the lane thread is still running this one.
      assertThat(queueOnComplete.get(10, TimeUnit.SECONDS)).isEmpty();
    }
  }

  @Test
  void anOperationNeedsAValidType() throws IOException {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      assertThatThrownBy(() ->
              backend
                  .bean(AiOperations.class)
                  .submit(Lane.INFERENCE, null, "bad type", null, null, (c, i, e) -> "", null))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }
}
