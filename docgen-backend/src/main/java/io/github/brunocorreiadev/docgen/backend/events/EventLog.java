package io.github.brunocorreiadev.docgen.backend.events;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The domain events of the Core, in the order their transactions committed (D-34).
 *
 * <p>The API streams them over SSE and replays them by id after a reconnection. Replay only works
 * if a reader that has seen id N can never later meet an id below N, so the ids must follow the
 * order of the commits, not the order in which transactions started. Three rules give that:
 *
 * <ol>
 *   <li>{@link #append} only buffers the event in the current transaction; nothing is written while
 *       the transaction runs.
 *   <li>Just before the commit, the transaction takes a commit lock, persists its events (each
 *       takes the next value of {@code domain_event_seq}) and keeps the lock until the commit has
 *       finished. Ids are therefore handed out in commit order.
 *   <li>Readers never ask beyond {@link #newest()}, the last id of a transaction that has finished
 *       committing. An id below it that has no row was rolled back, and never appears.
 * </ol>
 *
 * <p>The lock lives in this JVM. That is enough because only one process opens the database at a
 * time (D-30: the H2 file is locked, with no AUTO_SERVER).
 *
 * <p>Only the most recent {@link #RETAINED_IDS} ids are kept. A client that falls further behind
 * gets {@code stream.reset} from the API and reloads through the REST endpoints.
 */
@Service
public class EventLog {

  /** Longest payload, as JSON text ({@code domain_event.payload}). */
  public static final int MAX_PAYLOAD_LENGTH = 65_536;

  /** Most events one {@link #after} call returns. */
  public static final int MAX_BATCH = 500;

  /** Events older than the newest id minus this are pruned. */
  static final long RETAINED_IDS = 10_000;

  /** The log is pruned each time the newest id crosses a multiple of this, and once per run. */
  static final long PRUNE_EVERY = 1_000;

  private static final long UNKNOWN = -1;
  private static final Logger log = LoggerFactory.getLogger(EventLog.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @PersistenceContext private EntityManager entityManager;

  private final Clock clock;
  private final TransactionTemplate separateTransaction;

  // Held from the moment a transaction starts writing its events until its commit has finished.
  private final ReentrantLock commitLock = new ReentrantLock();
  // Readers wait on this condition for new events. java.util.concurrent locks, not synchronized:
  // the API's streams run on virtual threads, and Object.wait would pin their carrier threads.
  private final ReentrantLock signalLock = new ReentrantLock();
  private final Condition changed = signalLock.newCondition();
  // Last id of a finished commit; UNKNOWN until first read. Written only under commitLock.
  private volatile long committed = UNKNOWN;

  EventLog(Clock clock, PlatformTransactionManager transactionManager) {
    this.clock = clock;
    this.separateTransaction = new TransactionTemplate(transactionManager);
    this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /**
   * Adds an event to the current transaction. It is written just before the commit and is lost with
   * a rollback, so an event never describes a change that did not happen.
   *
   * @param taskId the task the event is about, or null
   * @param payload serialized as a JSON object; keep values to strings, numbers, booleans and null
   * @throws IllegalStateException outside a read-write transaction
   */
  public void append(EventType type, UUID taskId, Map<String, ?> payload) {
    append(type, taskId, null, payload);
  }

  /** {@link #append(EventType, UUID, Map)} for an event of an execution. */
  public void append(EventType type, UUID taskId, UUID executionId, Map<String, ?> payload) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(payload, "payload");
    if (!TransactionSynchronizationManager.isActualTransactionActive()
        || !TransactionSynchronizationManager.isSynchronizationActive()
        || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
      throw new IllegalStateException(
          "An event is appended in the read-write transaction of the change it describes");
    }
    String json = JSON.writeValueAsString(payload);
    if (json.length() > MAX_PAYLOAD_LENGTH) {
      throw new IllegalArgumentException("Event payload longer than " + MAX_PAYLOAD_LENGTH);
    }
    currentBatch()
        .add(new DomainEvent(type.wireName(), clock.instant(), taskId, executionId, json));
  }

  /** Id of the newest committed event; 0 when nothing was ever logged. */
  public long newest() {
    long value = committed;
    if (value != UNKNOWN) {
      return value;
    }
    // Under the commit lock, so no transaction is halfway through its commit while we read.
    commitLock.lock();
    try {
      if (committed == UNKNOWN) {
        Long max =
            entityManager
                .createQuery("select max(e.id) from DomainEvent e", Long.class)
                .getSingleResult();
        committed = max == null ? 0 : max;
      }
      return committed;
    } finally {
      commitLock.unlock();
    }
  }

  /** Id of the oldest event still kept, or empty when the log holds none. */
  @Transactional(readOnly = true)
  public OptionalLong oldest() {
    Long min =
        entityManager
            .createQuery("select min(e.id) from DomainEvent e", Long.class)
            .getSingleResult();
    return min == null ? OptionalLong.empty() : OptionalLong.of(min);
  }

  /**
   * The events with {@code cursor < id <= upTo}, in id order.
   *
   * @param upTo a value {@link #newest()} returned; asking beyond it could skip an event whose
   *     transaction is still committing
   * @param taskId only the events of this task, or all of them when null
   */
  @Transactional(readOnly = true)
  public List<EventRecord> after(long cursor, long upTo, UUID taskId, int limit) {
    if (limit < 1 || limit > MAX_BATCH) {
      throw new IllegalArgumentException("limit must be 1 to " + MAX_BATCH);
    }
    String where = taskId == null ? "" : " and e.taskId = :taskId";
    TypedQuery<DomainEvent> query =
        entityManager
            .createQuery(
                "select e from DomainEvent e where e.id > :cursor and e.id <= :upTo"
                    + where
                    + " order by e.id",
                DomainEvent.class)
            .setParameter("cursor", cursor)
            .setParameter("upTo", upTo)
            .setMaxResults(limit);
    if (taskId != null) {
      query.setParameter("taskId", taskId);
    }
    return query.getResultList().stream().map(DomainEvent::toRecord).toList();
  }

  /**
   * Waits until an event newer than {@code than} has committed.
   *
   * @param stop checked before each wait; {@link #wakeAll()} makes waiters check it again
   * @return whether an event newer than {@code than} has committed; false after the timeout or a
   *     stop
   */
  public boolean awaitNewer(long than, Duration timeout, BooleanSupplier stop)
      throws InterruptedException {
    newest(); // reads the log once, before taking the signal lock
    long nanos = timeout.toNanos();
    signalLock.lock();
    try {
      // committed is set before the signal, and the signal needs the lock we hold while checking:
      // a commit either is seen here or wakes the wait below. No wakeup is lost.
      while (committed <= than && !stop.getAsBoolean() && nanos > 0) {
        nanos = changed.awaitNanos(nanos);
      }
      return committed > than;
    } finally {
      signalLock.unlock();
    }
  }

  /** Wakes every {@link #awaitNewer} call so it checks its stop condition again. */
  public void wakeAll() {
    signalLock.lock();
    try {
      changed.signalAll();
    } finally {
      signalLock.unlock();
    }
  }

  /** Deletes the events with {@code id <= upTo}, in its own transaction. */
  void prune(long upTo) {
    if (upTo <= 0) {
      return;
    }
    try {
      Integer removed =
          separateTransaction.execute(status ->
              entityManager
                  .createQuery("delete from DomainEvent e where e.id <= :upTo")
                  .setParameter("upTo", upTo)
                  .executeUpdate());
      log.debug("Pruned {} events up to id {}", removed, upTo);
    } catch (RuntimeException e) {
      // Housekeeping only: the change that triggered it has already committed.
      log.warn("Could not prune the event log: {}", e.toString());
    }
  }

  /** Whether a commit that moved the newest id from {@code before} to {@code last} prunes. */
  static boolean crossesPruneMark(long before, long last) {
    return before == UNKNOWN || last / PRUNE_EVERY > before / PRUNE_EVERY;
  }

  private Batch currentBatch() {
    // Looked up among the synchronizations, not bound as a resource: a REQUIRES_NEW transaction
    // suspends the synchronizations of the outer one, so each transaction finds only its own batch.
    for (TransactionSynchronization synchronization :
        TransactionSynchronizationManager.getSynchronizations()) {
      if (synchronization instanceof Batch batch && batch.owner() == this) {
        return batch;
      }
    }
    Batch batch = new Batch();
    TransactionSynchronizationManager.registerSynchronization(batch);
    return batch;
  }

  /** The events of one transaction, and the commit protocol described on the class. */
  private final class Batch implements TransactionSynchronization {

    private final List<DomainEvent> events = new ArrayList<>();
    private boolean written;
    private boolean locked;
    private long before;
    private long last;

    EventLog owner() {
      return EventLog.this;
    }

    void add(DomainEvent event) {
      if (written) {
        throw new IllegalStateException("The events of this transaction are already written");
      }
      events.add(event);
    }

    @Override
    public void beforeCommit(boolean readOnly) {
      // The transaction's own changes reach the database first, so it holds every row lock it
      // needs before it waits for the commit lock. In the other order a transaction holding the
      // commit lock could wait for a row held by one waiting for the commit lock: a deadlock.
      entityManager.flush();
      commitLock.lock();
      locked = true;
      before = committed;
      for (DomainEvent event : events) {
        entityManager.persist(event);
      }
      entityManager.flush();
      written = true;
      last = events.getLast().id();
    }

    @Override
    public void afterCompletion(int status) {
      if (!locked) {
        return;
      }
      // UNKNOWN (a commit whose outcome is not known) counts as committed: if it in fact rolled
      // back, readers simply find no row for those ids.
      boolean visible = written && status != STATUS_ROLLED_BACK;
      try {
        if (visible) {
          committed = Math.max(committed, last);
        }
      } finally {
        commitLock.unlock();
      }
      if (visible) {
        wakeAll();
        if (crossesPruneMark(before, last)) {
          prune(last - RETAINED_IDS);
        }
      }
    }
  }
}
