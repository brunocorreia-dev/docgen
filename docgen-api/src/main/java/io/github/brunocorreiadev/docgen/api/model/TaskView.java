package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;

/**
 * The {@code Task} schema. {@code pendingApproval} and {@code failure} are written as {@code null}
 * when absent, as the contract lists them: a script reads the same keys in every state.
 */
public record TaskView(
    String id,
    String projectId,
    String request,
    String model,
    String state,
    PendingApprovalView pendingApproval,
    ProgressView progress,
    FailureView failure,
    String createdAt,
    String updatedAt) {

  /** The {@code PendingApproval} schema. */
  public record PendingApprovalView(String kind, int version, String requestedAt) {}

  /** The {@code TaskProgress} schema. */
  public record ProgressView(int completedSteps, Integer totalSteps, String currentStep) {}

  /** The {@code TaskFailure} schema. */
  public record FailureView(String code, String message, boolean recoverable) {}

  public static TaskView of(TaskInfo task) {
    TaskInfo.PendingApproval pending = task.pendingApproval();
    TaskInfo.Progress progress = task.progress();
    TaskInfo.Failure failure = task.failure();
    return new TaskView(
        task.id().toString(),
        task.projectId().toString(),
        task.request(),
        task.model(),
        task.state().name(),
        pending == null
            ? null
            : new PendingApprovalView(
                pending.kind().name(), pending.version(), pending.requestedAt().toString()),
        new ProgressView(progress.completedSteps(), progress.totalSteps(), progress.currentStep()),
        failure == null
            ? null
            : new FailureView(failure.code(), failure.message(), failure.recoverable()),
        task.createdAt().toString(),
        task.updatedAt().toString());
  }
}
