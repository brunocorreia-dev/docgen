package io.github.brunocorreiadev.docgen.backend.operations;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records operations and their state changes (EP02-T07). Java creates the operation id and persists
 * every state; running an operation is the job of the feature that creates it.
 */
@Service
public class OperationService {

  static final int MAX_PARAMETERS_LENGTH = 10_000;
  static final int MAX_ERROR_MESSAGE_LENGTH = 2_000;

  /** Error code of operations found unfinished when the application starts. */
  public static final String INTERRUPTED = "INTERRUPTED";

  private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,49}");

  private final OperationRepository operations;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  OperationService(OperationRepository operations, ApplicationEventPublisher events, Clock clock) {
    this.operations = operations;
    this.events = events;
    this.clock = clock;
  }

  /**
   * Records a new {@link OperationState#PENDING} operation.
   *
   * @param projectId the project it belongs to, or null for an operation outside any project
   * @param type upper-case identifier, e.g. {@code CODE_ANALYSIS}
   * @param model model used, if any
   * @param parameters parameters as JSON text, if any
   */
  @Transactional
  public OperationInfo create(UUID projectId, String type, String model, String parameters) {
    ThreadGuard.requireNotUiThread("create operation");
    requireCode(type, "type");
    if (model != null && (model.isBlank() || model.length() > 200)) {
      throw new IllegalArgumentException("Invalid model name");
    }
    if (parameters != null && parameters.length() > MAX_PARAMETERS_LENGTH) {
      throw new IllegalArgumentException("Parameters longer than " + MAX_PARAMETERS_LENGTH);
    }
    Operation operation =
        new Operation(UUID.randomUUID(), projectId, type, model, parameters, clock.instant());
    try {
      return changed(operations.saveAndFlush(operation));
    } catch (DataIntegrityViolationException e) {
      throw new IllegalArgumentException("No project " + projectId, e);
    }
  }

  @Transactional
  public OperationInfo start(UUID id) {
    return move(id, OperationState.RUNNING);
  }

  @Transactional
  public OperationInfo succeed(UUID id) {
    return move(id, OperationState.SUCCEEDED);
  }

  @Transactional
  public OperationInfo cancel(UUID id) {
    return move(id, OperationState.CANCELLED);
  }

  /**
   * Marks the operation as failed.
   *
   * @param code stable upper-case error code, e.g. {@code ENGINE_UNAVAILABLE}
   * @param message human-readable detail; truncated to {@value #MAX_ERROR_MESSAGE_LENGTH} chars
   */
  @Transactional
  public OperationInfo fail(UUID id, String code, String message) {
    requireCode(code, "error code");
    ThreadGuard.requireNotUiThread("update operation");
    Operation operation = find(id);
    operation.moveTo(OperationState.FAILED, clock.instant());
    operation.recordError(code, truncate(message));
    return changed(operation);
  }

  @Transactional(readOnly = true)
  public OperationInfo get(UUID id) {
    ThreadGuard.requireNotUiThread("read operation");
    return find(id).toInfo();
  }

  /** The project's operations, newest first. */
  @Transactional(readOnly = true)
  public List<OperationInfo> history(UUID projectId) {
    ThreadGuard.requireNotUiThread("read operations");
    return operations.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
        .map(Operation::toInfo)
        .toList();
  }

  /** The project's newest operations of a type, newest first; 20 at most. */
  @Transactional(readOnly = true)
  public List<OperationInfo> newest(UUID projectId, String type) {
    ThreadGuard.requireNotUiThread("read operations");
    return operations.findTop20ByProjectIdAndTypeOrderByCreatedAtDesc(projectId, type).stream()
        .map(Operation::toInfo)
        .toList();
  }

  /** The operation, or empty when there is none with this id. */
  @Transactional(readOnly = true)
  public Optional<OperationInfo> find(UUID projectId, String type, UUID id) {
    ThreadGuard.requireNotUiThread("read operation");
    return operations
        .findById(id)
        .map(Operation::toInfo)
        .filter(found -> projectId.equals(found.projectId()) && type.equals(found.type()));
  }

  /** The newest operations of every project and outside any project, newest first. */
  @Transactional(readOnly = true)
  public List<OperationInfo> recent() {
    ThreadGuard.requireNotUiThread("read operations");
    return operations.findTop200ByOrderByCreatedAtDesc().stream().map(Operation::toInfo).toList();
  }

  /**
   * Fails every operation left {@code PENDING} or {@code RUNNING} by a previous run of the
   * application: nothing executes them any more, and none is resumed automatically.
   *
   * @return how many were marked {@value #INTERRUPTED}
   */
  @Transactional
  public int failInterrupted() {
    List<Operation> unfinished =
        operations.findByStateIn(EnumSet.of(OperationState.PENDING, OperationState.RUNNING));
    for (Operation operation : unfinished) {
      operation.moveTo(OperationState.FAILED, clock.instant());
      operation.recordError(INTERRUPTED, "The application stopped before the operation finished");
      changed(operation);
    }
    return unfinished.size();
  }

  private OperationInfo move(UUID id, OperationState next) {
    ThreadGuard.requireNotUiThread("update operation");
    Operation operation = find(id);
    operation.moveTo(next, clock.instant());
    return changed(operation);
  }

  private OperationInfo changed(Operation operation) {
    OperationInfo info = operation.toInfo();
    events.publishEvent(new OperationChanged(info));
    return info;
  }

  private Operation find(UUID id) {
    return operations
        .findById(Objects.requireNonNull(id, "id"))
        .orElseThrow(() -> new IllegalArgumentException("No operation " + id));
  }

  private static void requireCode(String value, String what) {
    if (value == null || !CODE.matcher(value).matches()) {
      throw new IllegalArgumentException("Invalid " + what + ": " + value);
    }
  }

  private static String truncate(String message) {
    if (message == null || message.length() <= MAX_ERROR_MESSAGE_LENGTH) {
      return message;
    }
    return message.substring(0, MAX_ERROR_MESSAGE_LENGTH);
  }
}
