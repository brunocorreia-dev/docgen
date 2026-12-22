package io.github.brunocorreiadev.docgen.backend.tasks;

import java.time.Instant;
import java.util.UUID;

/**
 * A task as the rest of the application sees it: the shape of the contract's {@code Task} schema,
 * so the API (B4) maps it field by field.
 *
 * @param model the model the agents use; null only for a task older than the agents
 * @param pendingApproval what the task waits for; null unless it is {@code WAITING_APPROVAL}
 * @param failure why it failed; null unless it is {@code FAILED}
 */
public record TaskInfo(
    UUID id,
    UUID projectId,
    String request,
    String model,
    TaskState state,
    PendingApproval pendingApproval,
    Progress progress,
    Failure failure,
    Instant createdAt,
    Instant updatedAt) {

  /**
   * @param version version of the plan or change set; an approval must name it
   */
  public record PendingApproval(ApprovalKind kind, int version, Instant requestedAt) {}

  /**
   * @param totalSteps steps of the latest plan; null until a plan exists
   * @param currentStep title of the step in progress, if one is
   */
  public record Progress(int completedSteps, Integer totalSteps, String currentStep) {}

  /**
   * @param code stable code, e.g. {@code INTERRUPTED}, {@code ITERATION_LIMIT}
   * @param recoverable whether {@code resume} may continue the task from its last checkpoint
   */
  public record Failure(String code, String message, boolean recoverable) {}
}
