package io.github.brunocorreiadev.docgen.api.analyses;

import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Holds the lanes of the AI queue while open, as a model that takes long does: these tests have no
 * engine, so an operation would fail before anyone could look at it. The queue calls its listeners
 * on the lane's own thread, right before it runs an operation.
 */
public final class BusyLane implements AutoCloseable {

  private final AiOperations ai;
  private final CountDownLatch release = new CountDownLatch(1);
  private final Runnable hold = this::hold;

  public BusyLane(TestServer server) {
    ai = server.bean(AiOperations.class);
    ai.addQueueListener(hold);
  }

  private void hold() {
    if (!Thread.currentThread().getName().startsWith("docgen-ai-")) {
      return; // Whoever asks or cancels must not wait.
    }
    try {
      release.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @Override
  public void close() {
    release.countDown();
    ai.removeQueueListener(hold);
  }
}
