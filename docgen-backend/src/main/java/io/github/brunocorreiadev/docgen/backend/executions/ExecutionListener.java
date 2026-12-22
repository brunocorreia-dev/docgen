package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalDecided;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskTransitioned;
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Keeps an execution in step with its task: what the user decides and how the task ends.
 *
 * <p>Synchronous on purpose, like {@code TaskEventRecorder}: it runs in the transaction of the
 * change, which holds the task's lock, so a decision and its operation never disagree.
 */
@Component
class ExecutionListener {

  private final ExecutionRepository executions;
  private final ExecutionStepRepository steps;
  private final ExecutionOperationRepository operations;
  private final ExecutionWorkflow workflow;
  private final ExecutionLog log;
  private final Clock clock;

  ExecutionListener(
      ExecutionRepository executions,
      ExecutionStepRepository steps,
      ExecutionOperationRepository operations,
      ExecutionWorkflow workflow,
      ExecutionLog log,
      Clock clock) {
    this.executions = executions;
    this.steps = steps;
    this.operations = operations;
    this.workflow = workflow;
    this.log = log;
    this.clock = clock;
  }

  @EventListener
  void on(ApprovalDecided decided) {
    if (decided.kind() != ApprovalKind.OPERATION) {
      return;
    }
    operations
        .findByTaskIdAndNumber(decided.taskId(), decided.version())
        .ifPresent(operation -> decided(operation, decided));
  }

  private void decided(ExecutionOperation operation, ApprovalDecided decided) {
    OperationStatus status =
        switch (decided.decision()) {
          case APPROVED -> OperationStatus.APPROVED;
          case REJECTED -> OperationStatus.REJECTED;
          case WITHDRAWN -> OperationStatus.WITHDRAWN;
          case PENDING -> throw new IllegalStateException("not a decision");
        };
    operation.decide(status, decided.comment(), clock.instant());
    Execution execution = executions.findById(operation.executionId()).orElseThrow();
    // A rejected deletion is left out and the step goes on; rejected changes are proposed again,
    // with the user's words (D-48).
    if (status == OperationStatus.WITHDRAWN
        || (status == OperationStatus.REJECTED
            && operation.kind() == OperationKind.CHANGE_SET
            && !unwantedDocumentation(operation))) {
      workflow.askAgain(execution, operation);
    }
    if (decided.decision() != ApprovalState.WITHDRAWN) {
      log.add(
          execution,
          LogLevel.INFO,
          "Operation "
              + operation.number()
              + " was "
              + status.name().toLowerCase(Locale.ROOT)
              + " by the user");
    }
  }

  /**
   * Nobody asked for the documentation step (D-49), so it does not insist: rejected twice, it is
   * left out, and the user is not kept from the end of the task by it.
   */
  private boolean unwantedDocumentation(ExecutionOperation operation) {
    boolean documents =
        operation.stepIndex() != null
            && steps
                .findByExecutionIdAndIndex(operation.executionId(), operation.stepIndex())
                .filter(step -> step.origin() == StepOrigin.DOCUMENTATION)
                .isPresent();
    return documents
        && operations.findByExecutionIdOrderByNumberAsc(operation.executionId()).stream()
                .filter(other ->
                    Objects.equals(other.stepIndex(), operation.stepIndex())
                        && other.kind() == OperationKind.CHANGE_SET
                        && other.state() == OperationStatus.REJECTED)
                .count()
            > 1;
  }

  @EventListener
  void on(TaskTransitioned transition) {
    switch (transition.to()) {
      case COMPLETED -> end(transition, ExecutionState.SUCCEEDED, StepState.SUCCEEDED);
      case FAILED -> end(transition, ExecutionState.FAILED, StepState.FAILED);
      case CANCELLED -> end(transition, ExecutionState.CANCELLED, StepState.SKIPPED);
      case EXECUTING -> {
        if (transition.from() == TaskState.FAILED) {
          reopen(transition);
        }
      }
      case PLANNING -> {
        if (transition.from() == TaskState.FAILED) {
          executions
              .findTopByTaskIdOrderByNumberDesc(transition.taskId())
              .ifPresent(this::closeOperations); // A new plan is coming: what was open is over.
        }
      }
      default -> {
        // Nothing of the execution changes.
      }
    }
  }

  private void end(TaskTransitioned transition, ExecutionState end, StepState running) {
    Execution execution =
        executions
            .findTopByTaskIdOrderByNumberDesc(transition.taskId())
            .filter(latest -> latest.state() == ExecutionState.RUNNING)
            .orElse(null);
    if (execution == null) {
      return; // The task ended before, or without, an execution.
    }
    for (ExecutionStep step : steps.findByExecutionIdOrderByIndexAsc(execution.id())) {
      if (step.state() == StepState.RUNNING) {
        step.finish(running, clock.instant());
        log.stepCompleted(execution, step);
      }
    }
    if (end == ExecutionState.CANCELLED) {
      closeOperations(execution);
    }
    execution.finish(end, clock.instant());
    switch (end) {
      case SUCCEEDED -> log.add(execution, LogLevel.INFO, "Execution finished");
      case CANCELLED -> log.add(execution, LogLevel.WARN, "Execution cancelled by the user");
      default -> log.add(execution, LogLevel.ERROR, "Execution stopped: " + transition.reason());
    }
  }

  private void reopen(TaskTransitioned transition) {
    executions
        .findTopByTaskIdOrderByNumberDesc(transition.taskId())
        .filter(latest -> latest.state() == ExecutionState.FAILED)
        .ifPresent(execution -> {
          for (ExecutionOperation operation :
              operations.findByExecutionIdOrderByNumberAsc(execution.id())) {
            if (operation.stepIndex() == null && !operation.state().isFinal()) {
              // The user may have changed files meanwhile: every verification starts over.
              operation.finish(OperationStatus.WITHDRAWN, null, clock.instant());
            }
          }
          execution.reopen();
          log.add(execution, LogLevel.INFO, "Execution resumed");
        });
  }

  /**
   * Ends what was not finished. An operation that is running is left to who runs it, when there is
   * someone: a cancelled task still records what its last write did. After a failure nobody does.
   */
  private void closeOperations(Execution execution) {
    boolean abandoned = execution.state() == ExecutionState.FAILED;
    for (ExecutionOperation operation :
        operations.findByExecutionIdOrderByNumberAsc(execution.id())) {
      switch (operation.state()) {
        case PROPOSED, APPROVED ->
            operation.finish(OperationStatus.WITHDRAWN, null, clock.instant());
        case RUNNING -> {
          if (abandoned) {
            operation.finish(
                OperationStatus.FAILED,
                operation.comment() != null
                    ? operation.comment() // Which files it left changed is already known.
                    : "Interrupted: some of its files may have been written",
                clock.instant());
          }
        }
        default -> {
          // Already over; one that waits was withdrawn with its approval.
        }
      }
    }
  }
}
