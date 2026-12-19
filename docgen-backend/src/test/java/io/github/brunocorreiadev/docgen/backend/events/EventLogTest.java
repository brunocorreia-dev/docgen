package io.github.brunocorreiadev.docgen.backend.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The guarantee replay rests on (D-34): a reader that only reads up to {@link EventLog#newest()}
 * sees every committed event exactly once, in commit order, even while transactions commit out of
 * the order they started.
 */
class EventLogTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static EventLog log;
  private static TransactionTemplate transactions;
  private static JdbcTemplate jdbc;
  private static ProjectService projects;
  private static TaskService tasks;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    log = backend.bean(EventLog.class);
    transactions = new TransactionTemplate(backend.bean(PlatformTransactionManager.class));
    jdbc = backend.bean(JdbcTemplate.class);
    projects = backend.bean(ProjectService.class);
    tasks = backend.bean(TaskService.class);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void anEventIsWrittenOnlyByTheTransactionOfItsChange() {
    assertThatThrownBy(() -> log.append(EventType.TASK_PROGRESS, null, Map.of()))
        .isInstanceOf(IllegalStateException.class);
    TransactionTemplate readOnly =
        new TransactionTemplate(backend.bean(PlatformTransactionManager.class));
    readOnly.setReadOnly(true);
    readOnly.executeWithoutResult(status ->
        assertThatThrownBy(() -> log.append(EventType.TASK_PROGRESS, null, Map.of()))
            .isInstanceOf(IllegalStateException.class));
  }

  @Test
  void aCommitPublishesItsEventsAndARollbackLeavesNone() {
    long start = log.newest();

    transactions.executeWithoutResult(status -> {
      log.append(EventType.TASK_PROGRESS, null, Map.of("message", "lost"));
      status.setRollbackOnly();
    });
    assertThat(log.newest()).isEqualTo(start);

    transactions.executeWithoutResult(status -> {
      log.append(EventType.TASK_PROGRESS, null, Map.of("message", "first"));
      log.append(EventType.EXECUTION_LOG, null, Map.of("message", "second"));
    });

    List<EventRecord> events = log.after(start, log.newest(), null, EventLog.MAX_BATCH);
    assertThat(events)
        .extracting(EventRecord::type, EventRecord::payload)
        .containsExactly(
            tuple("task.progress", "{\"message\":\"first\"}"),
            tuple("execution.log", "{\"message\":\"second\"}"));
    assertThat(events.get(1).id()).isGreaterThan(events.get(0).id());
    assertThat(log.newest()).isEqualTo(events.get(1).id());
  }

  @Test
  void aTransactionThatStartedFirstButCommitsLastGetsTheHigherId() throws Exception {
    long start = log.newest();
    CountDownLatch appended = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);

    CompletableFuture<Void> slow =
        CompletableFuture.runAsync(() ->
            transactions.executeWithoutResult(status -> {
              log.append(EventType.TASK_PROGRESS, null, Map.of("message", "slow"));
              appended.countDown();
              await(release);
            }));
    assertThat(appended.await(10, TimeUnit.SECONDS)).isTrue();
    transactions.executeWithoutResult(
        status -> log.append(EventType.TASK_PROGRESS, null, Map.of("message", "fast")));

    // The slow transaction has not committed: readers stop before anything it may write.
    List<EventRecord> visible = log.after(start, log.newest(), null, EventLog.MAX_BATCH);
    assertThat(visible).extracting(EventRecord::payload).containsExactly("{\"message\":\"fast\"}");

    release.countDown();
    slow.get(10, TimeUnit.SECONDS);
    List<EventRecord> all = log.after(start, log.newest(), null, EventLog.MAX_BATCH);
    assertThat(all)
        .extracting(EventRecord::payload)
        .containsExactly("{\"message\":\"fast\"}", "{\"message\":\"slow\"}");
  }

  @Test
  void aReaderThatFollowsTheNewestIdMissesNothingUnderConcurrentWriters() throws Exception {
    int writers = 4;
    int transactionsEach = 40;
    long start = log.newest();
    AtomicBoolean done = new AtomicBoolean();
    List<CompletableFuture<Void>> running = new ArrayList<>();
    for (int w = 0; w < writers; w++) {
      int writer = w;
      running.add(
          CompletableFuture.runAsync(() -> {
            for (int t = 0; t < transactionsEach; t++) {
              int number = t;
              transactions.executeWithoutResult(status ->
                  log.append(
                      EventType.TASK_PROGRESS, null, Map.of("message", writer + ":" + number)));
            }
          }));
    }
    CompletableFuture<Void> all =
        CompletableFuture.allOf(running.toArray(CompletableFuture[]::new));
    all.whenComplete((ignored, error) -> done.set(true));

    // The reader of an SSE stream, in miniature.
    List<Long> seen = new ArrayList<>();
    long cursor = start;
    while (!done.get() || cursor < log.newest()) {
      long upTo = log.newest();
      List<EventRecord> batch = log.after(cursor, upTo, null, 7);
      batch.forEach(event -> seen.add(event.id()));
      cursor = batch.size() == 7 ? batch.getLast().id() : upTo;
      if (batch.isEmpty()) {
        log.awaitNewer(cursor, Duration.ofMillis(50), () -> false);
      }
    }
    all.get(30, TimeUnit.SECONDS);

    assertThat(seen).hasSize(writers * transactionsEach).isSorted();
    assertThat(new HashSet<>(seen)).hasSize(seen.size());
  }

  @Test
  void aWaiterWakesOnACommitAtTheTimeoutOrWhenAskedToStop() throws Exception {
    long start = log.newest();
    assertThat(log.awaitNewer(start, Duration.ofMillis(50), () -> false)).isFalse();

    CompletableFuture<Boolean> waiting =
        CompletableFuture.supplyAsync(() -> awaitNewer(start, Duration.ofSeconds(20), () -> false));
    Thread.sleep(100);
    transactions.executeWithoutResult(
        status -> log.append(EventType.TASK_PROGRESS, null, Map.of("message", "wake")));
    assertThat(waiting.get(10, TimeUnit.SECONDS)).isTrue();

    long now = log.newest();
    AtomicBoolean stop = new AtomicBoolean();
    CompletableFuture<Boolean> stopped =
        CompletableFuture.supplyAsync(() -> awaitNewer(now, Duration.ofSeconds(20), stop::get));
    Thread.sleep(100);
    stop.set(true);
    log.wakeAll();
    assertThat(stopped.get(10, TimeUnit.SECONDS)).isFalse();
  }

  @Test
  void theFilterKeepsTheEventsOfOneTaskAndRemovingTheProjectRemovesThem() throws IOException {
    UUID project =
        projects.create("events", Files.createDirectories(temp.resolve("repo")).toString()).id();
    long start = log.newest();
    UUID first = tasks.create(project, "first").id();
    UUID second = tasks.create(project, "second").id();

    assertThat(log.after(start, log.newest(), second, EventLog.MAX_BATCH))
        .extracting(EventRecord::taskId)
        .containsOnly(second)
        .isNotEmpty();
    assertThat(log.after(start, log.newest(), null, EventLog.MAX_BATCH))
        .extracting(EventRecord::taskId)
        .contains(first, second);

    // A project with active tasks cannot be removed; cancelled ones can.
    tasks.cancel(first);
    tasks.cancel(second);
    projects.remove(project);
    assertThat(log.after(start, log.newest(), null, EventLog.MAX_BATCH))
        .extracting(EventRecord::taskId)
        .doesNotContain(first, second);
  }

  @Test
  void pruningKeepsTheNewestIdsAndRunsWhenAThousandMarkIsCrossed() {
    assertThat(EventLog.crossesPruneMark(-1, 5)).isTrue();
    assertThat(EventLog.crossesPruneMark(998, 999)).isFalse();
    assertThat(EventLog.crossesPruneMark(999, 1000)).isTrue();
    assertThat(EventLog.crossesPruneMark(1500, 2001)).isTrue();

    transactions.executeWithoutResult(status -> {
      for (int i = 0; i < 3; i++) {
        log.append(EventType.TASK_PROGRESS, null, Map.of("message", "old " + i));
      }
    });
    long newest = log.newest();
    log.prune(newest - 1);

    assertThat(log.oldest()).hasValue(newest);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM domain_event", Long.class)).isEqualTo(1);
    // The id is never handed out again.
    transactions.executeWithoutResult(
        status -> log.append(EventType.TASK_PROGRESS, null, Map.of("message", "new")));
    assertThat(log.newest()).isGreaterThan(newest);
  }

  @Test
  void aPayloadTooLongIsRefused() {
    String text = "x".repeat(EventLog.MAX_PAYLOAD_LENGTH);
    transactions.executeWithoutResult(status ->
        assertThatThrownBy(() -> log.append(EventType.EXECUTION_LOG, null, Map.of("message", text)))
            .isInstanceOf(IllegalArgumentException.class));
  }

  private static boolean awaitNewer(long than, Duration timeout, BooleanSupplier stop) {
    try {
      return log.awaitNewer(than, timeout, stop);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
