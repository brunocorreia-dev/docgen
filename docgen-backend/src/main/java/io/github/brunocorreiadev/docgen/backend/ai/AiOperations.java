package io.github.brunocorreiadev.docgen.backend.ai;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.metrics.OperationMetricCollector;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Runs AI operations through the engine, one at a time per {@link Lane} (D-24), with a visible
 * queue and cancellation of queued and running operations.
 *
 * <p>Every operation is persisted: {@code PENDING} when queued, {@code RUNNING} when its turn
 * comes, then {@code SUCCEEDED}, {@code CANCELLED} or {@code FAILED} with the engine's error code
 * ({@code ENGINE_UNAVAILABLE} when the engine cannot be reached).
 */
@Service
public class AiOperations implements AutoCloseable {

  /** Error code of an operation that broke inside DocGen, not in the engine. */
  public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

  /** Error code of an operation that found no engine to run it. */
  public static final String ENGINE_UNAVAILABLE = "ENGINE_UNAVAILABLE";

  private static final Duration CANCEL_RETRY = Duration.ofMillis(100);
  private static final int CANCEL_ATTEMPTS = 50;
  private static final Duration CLOSE_WAIT = Duration.ofSeconds(5);
  private static final Logger log = LoggerFactory.getLogger(AiOperations.class);

  private final EngineProcessManager engine;
  private final OperationService operations;
  private final BackgroundTaskExecutor background;
  private final MetricsService metrics;
  private final Map<Lane, Worker> workers = new EnumMap<>(Lane.class);
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
  private volatile boolean closed;

  AiOperations(
      EngineProcessManager engine,
      OperationService operations,
      BackgroundTaskExecutor background,
      MetricsService metrics) {
    this.engine = engine;
    this.operations = operations;
    this.background = background;
    this.metrics = metrics;
    for (Lane lane : Lane.values()) {
      Worker worker = new Worker(lane);
      workers.put(lane, worker);
      worker.thread.start();
    }
  }

  /**
   * Queues an operation. Persists it as {@code PENDING} before returning.
   *
   * @param parameters JSON text recorded with the operation, or null
   * @param onEvent receives every stream event, on the lane's thread
   */
  public <T> AiTicket<T> submit(
      Lane lane,
      UUID projectId,
      String type,
      String model,
      String parameters,
      EngineCall<T> call,
      Consumer<StreamEvent> onEvent) {
    return submit(lane, projectId, type, model, parameters, false, call, onEvent);
  }

  /**
   * As above, for work that may find the engine stopped, as in the server, where it only runs once
   * something needs it.
   *
   * @param startsEngine whether to start a stopped engine when the operation's turn comes
   */
  public <T> AiTicket<T> submit(
      Lane lane,
      UUID projectId,
      String type,
      String model,
      String parameters,
      boolean startsEngine,
      EngineCall<T> call,
      Consumer<StreamEvent> onEvent) {
    ThreadGuard.requireNotUiThread("queue AI operation");
    Objects.requireNonNull(call, "call");
    if (closed) {
      throw new IllegalStateException("DocGen is closing");
    }
    OperationInfo operation = operations.create(projectId, type, model, parameters);
    Job<T> job =
        new Job<>(
            new QueuedOperation(operation.id(), lane, projectId, type, model, false),
            startsEngine,
            call,
            new OperationMetricCollector(operation.id(), onEvent == null ? event -> {} : onEvent));
    if (!workers.get(lane).add(job)) {
      operations.cancel(operation.id());
      throw new IllegalStateException("DocGen is closing");
    }
    notifyListeners();
    return new AiTicket<>(operation.id(), job.future);
  }

  /**
   * Cancels a queued operation at once, or asks the engine to stop a running one; its ticket then
   * completes with {@code CANCELLED}.
   *
   * @return false when no queued or running operation has this id
   */
  public boolean cancel(UUID operationId) {
    ThreadGuard.requireNotUiThread("cancel AI operation");
    for (Worker worker : workers.values()) {
      Optional<Job<?>> removed = worker.removePending(operationId);
      if (removed.isPresent()) {
        operations.cancel(operationId);
        notifyListeners();
        removed.get().future.completeExceptionally(cancelled("cancelled before it started"));
        return true;
      }
      if (worker.markCancelRequested(operationId)) {
        background.submit(() -> {
          askEngineToCancel(worker, operationId);
          return null;
        });
        return true;
      }
    }
    return false;
  }

  /** The lane's running operation first, then the waiting ones in order. */
  public List<QueuedOperation> queue(Lane lane) {
    return workers.get(lane).snapshot();
  }

  /** Called after every queue change, on the thread that made it. */
  public void addQueueListener(Runnable listener) {
    listeners.add(Objects.requireNonNull(listener, "listener"));
  }

  public void removeQueueListener(Runnable listener) {
    listeners.remove(listener);
  }

  /**
   * The engine knows an operation only once its request arrived, so a cancel sent right after the
   * start may find nothing: it is retried for a few seconds while the operation still runs.
   */
  private void askEngineToCancel(Worker worker, UUID operationId) throws InterruptedException {
    for (int attempt = 0; attempt < CANCEL_ATTEMPTS && worker.isRunning(operationId); attempt++) {
      try {
        engine.client().cancel(operationId);
        return;
      } catch (EngineException e) {
        if (e.code() != ErrorCode.OPERATION_NOT_FOUND) {
          log.warn("Engine refused to cancel operation {}: {}", operationId, e.code());
          return;
        }
      } catch (EngineUnavailableException e) {
        return;
      }
      Thread.sleep(CANCEL_RETRY);
    }
  }

  private void notifyListeners() {
    for (Runnable listener : listeners) {
      try {
        listener.run();
      } catch (RuntimeException e) {
        log.warn("Queue listener failed", e);
      }
    }
  }

  private static EngineException cancelled(String message) {
    return new EngineException(ErrorCode.CANCELLED, message);
  }

  /**
   * Stops the lanes before the database closes: queued operations are cancelled and recorded as
   * such, the engine is asked to stop the running ones, and each lane's thread is given a few
   * seconds, in all, to record how its operation ended. One still running after that is left to
   * {@link io.github.brunocorreiadev.docgen.backend.operations.InterruptedOperationsRecovery} at
   * the next start.
   */
  @Override
  public void close() {
    closed = true;
    for (Worker worker : workers.values()) {
      for (Job<?> job : worker.close()) {
        try {
          operations.cancel(job.id());
        } catch (RuntimeException e) {
          log.debug("Could not record the cancellation of operation {}", job.id(), e);
        }
        job.future.completeExceptionally(cancelled("DocGen closed before it started"));
      }
      worker
          .runningId()
          .ifPresent(id -> {
            try {
              engine.client().cancel(id);
            } catch (RuntimeException e) {
              log.debug("Could not ask the engine to cancel operation {}", id, e);
            }
          });
    }
    // No interrupt: a lane thread interrupted while it writes to H2 would make the database close
    // its file. A closed lane ends by itself once its operation is over.
    long deadline = System.nanoTime() + CLOSE_WAIT.toNanos();
    for (Worker worker : workers.values()) {
      try {
        long left = Math.max(1, (deadline - System.nanoTime()) / 1_000_000);
        worker.thread.join(left);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
      if (worker.thread.isAlive()) {
        log.warn(
            "AI lane {} still busy at close; its operation is recovered at the next start",
            worker.lane);
      }
    }
  }

  /** One queued operation. */
  private final class Job<T> {
    final QueuedOperation info;
    final boolean startsEngine;
    final EngineCall<T> call;
    final OperationMetricCollector collector;
    final CompletableFuture<T> future = new CompletableFuture<>();
    volatile boolean cancelRequested;

    Job(
        QueuedOperation info,
        boolean startsEngine,
        EngineCall<T> call,
        OperationMetricCollector collector) {
      this.info = info;
      this.startsEngine = startsEngine;
      this.call = call;
      this.collector = collector;
    }

    UUID id() {
      return info.operationId();
    }

    Runnable execute() {
      UUID id = id();
      try {
        if (cancelRequested) {
          operations.cancel(id);
          metrics.recordOperationMetric(collector.finish());
          return () -> future.completeExceptionally(cancelled("cancelled before it started"));
        }
        operations.start(id);
        collector.markStarted();
        if (startsEngine) {
          requireEngine();
          // A cancel that came while it started found no engine to pass it on to.
          if (cancelRequested) {
            throw cancelled("cancelled before it reached the engine");
          }
        }
        T value = call.run(engine.client(), id, collector);
        if (cancelRequested) {
          // The engine finished before the cancel reached it; the user still asked to stop.
          operations.cancel(id);
          metrics.recordOperationMetric(collector.finish());
          return () -> future.completeExceptionally(cancelled("cancelled"));
        }
        operations.succeed(id);
        metrics.recordOperationMetric(collector.finish());
        return () -> future.complete(value);
      } catch (EngineUnavailableException e) {
        return finish(id, ENGINE_UNAVAILABLE, e.getMessage(), e);
      } catch (EngineException e) {
        if (e.code() == ErrorCode.CANCELLED) {
          operations.cancel(id);
          metrics.recordOperationMetric(collector.finish());
          return () -> future.completeExceptionally(e);
        }
        return finish(id, e.code().name(), e.getMessage(), e);
      } catch (RuntimeException e) {
        log.error("AI operation {} failed inside DocGen", id, e);
        return finish(id, INTERNAL_ERROR, "Unexpected error: " + e.getClass().getSimpleName(), e);
      }
    }

    private void requireEngine() {
      if (engine.status().state() == EngineStatus.State.AVAILABLE) {
        return;
      }
      EngineStatus status = engine.start();
      if (status.state() != EngineStatus.State.AVAILABLE) {
        throw new EngineUnavailableException(
            "the engine is not available"
                + (status.detail() == null ? "" : ": " + status.detail()));
      }
    }

    private Runnable finish(UUID id, String code, String message, RuntimeException failure) {
      try {
        operations.fail(id, code, message);
      } catch (RuntimeException e) {
        log.warn("Could not record the failure of operation {}", id, e);
      }
      metrics.recordOperationMetric(collector.finish());
      return () -> future.completeExceptionally(failure);
    }
  }

  /** A lane: a queue and the one thread that works through it. */
  private final class Worker {
    final Lane lane;
    final Thread thread;
    final Deque<Job<?>> pending = new ArrayDeque<>();
    Job<?> running;
    boolean stopped;

    Worker(Lane lane) {
      this.lane = lane;
      this.thread =
          Thread.ofPlatform()
              .daemon()
              .name("docgen-ai-" + lane.name().toLowerCase(java.util.Locale.ROOT))
              .unstarted(this::loop);
    }

    /** False when the lane is closed: the job was not queued. */
    synchronized boolean add(Job<?> job) {
      if (stopped) {
        return false;
      }
      pending.addLast(job);
      notifyAll();
      return true;
    }

    /**
     * Takes no more jobs, and hands back the ones that were waiting. The running one is marked in
     * the same step: marked later, it could end in between and be recorded as a success.
     */
    synchronized List<Job<?>> close() {
      stopped = true;
      if (running != null) {
        running.cancelRequested = true;
      }
      List<Job<?>> waiting = List.copyOf(pending);
      pending.clear();
      notifyAll();
      return waiting;
    }

    synchronized Optional<UUID> runningId() {
      return Optional.ofNullable(running).map(Job::id);
    }

    synchronized Optional<Job<?>> removePending(UUID id) {
      for (Job<?> job : pending) {
        if (job.id().equals(id)) {
          pending.remove(job);
          return Optional.of(job);
        }
      }
      return Optional.empty();
    }

    synchronized boolean markCancelRequested(UUID id) {
      if (running != null && running.id().equals(id)) {
        running.cancelRequested = true;
        return true;
      }
      return false;
    }

    synchronized boolean isRunning(UUID id) {
      return running != null && running.id().equals(id);
    }

    synchronized List<QueuedOperation> snapshot() {
      List<QueuedOperation> list = new ArrayList<>();
      if (running != null) {
        QueuedOperation info = running.info;
        list.add(
            new QueuedOperation(
                info.operationId(), lane, info.projectId(), info.type(), info.model(), true));
      }
      for (Job<?> job : pending) {
        list.add(job.info);
      }
      return List.copyOf(list);
    }

    /** The next job, or null once the lane is closed. */
    private synchronized Job<?> next() throws InterruptedException {
      while (pending.isEmpty() && !stopped) {
        wait();
      }
      if (stopped) {
        return null;
      }
      running = pending.removeFirst();
      return running;
    }

    private void loop() {
      try {
        while (!Thread.currentThread().isInterrupted()) {
          Job<?> job = next();
          if (job == null) {
            return;
          }
          notifyListeners();
          Runnable complete = null;
          try {
            complete = job.execute();
          } finally {
            synchronized (this) {
              running = null;
            }
            notifyListeners();
            if (complete != null) {
              complete.run();
            }
          }
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
