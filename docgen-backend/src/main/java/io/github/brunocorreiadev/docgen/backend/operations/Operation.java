package io.github.brunocorreiadev.docgen.backend.operations;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "operation")
class Operation {

  @Id private UUID id;

  @Column(name = "project_id")
  private UUID projectId;

  @Column(name = "operation_type", nullable = false, length = 50)
  private String type;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private OperationState state;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "started_at")
  private Instant startedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  @Column(length = 200)
  private String model;

  @Column(length = OperationService.MAX_PARAMETERS_LENGTH)
  private String parameters;

  @Column(name = "error_code", length = 50)
  private String errorCode;

  @Column(name = "error_message", length = OperationService.MAX_ERROR_MESSAGE_LENGTH)
  private String errorMessage;

  @Version private long version;

  protected Operation() {}

  Operation(
      UUID id, UUID projectId, String type, String model, String parameters, Instant createdAt) {
    this.id = id;
    this.projectId = projectId;
    this.type = type;
    this.model = model;
    this.parameters = parameters;
    this.state = OperationState.PENDING;
    this.createdAt = createdAt;
  }

  /** Moves to {@code next}, or throws if the life cycle does not allow it. */
  void moveTo(OperationState next, Instant now) {
    if (!state.canMoveTo(next)) {
      throw new IllegalOperationTransitionException(id, state, next);
    }
    if (next == OperationState.RUNNING) {
      startedAt = now;
    }
    if (next.isFinal()) {
      finishedAt = now;
    }
    state = next;
  }

  void recordError(String code, String message) {
    this.errorCode = code;
    this.errorMessage = message;
  }

  OperationInfo toInfo() {
    return new OperationInfo(
        id,
        projectId,
        type,
        state,
        createdAt,
        startedAt,
        finishedAt,
        model,
        parameters,
        errorCode,
        errorMessage);
  }
}
