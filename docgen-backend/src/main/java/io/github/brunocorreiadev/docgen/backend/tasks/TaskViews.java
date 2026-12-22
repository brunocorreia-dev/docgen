package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Turns rows into the records that leave the Core. No entity is returned by a public method. */
@Component
class TaskViews {

  private final ApprovalRepository approvals;
  private final PlanStepRepository steps;

  TaskViews(ApprovalRepository approvals, PlanStepRepository steps) {
    this.approvals = approvals;
    this.steps = steps;
  }

  TaskInfo info(Task task) {
    TaskInfo.PendingApproval pending =
        task.state() == TaskState.WAITING_APPROVAL
            ? approvals
                .findByTaskIdAndState(task.id(), ApprovalState.PENDING)
                .map(Approval::toPending)
                .orElse(null)
            : null;
    return info(task, pending);
  }

  /** Infos of a page of tasks, with one query for all their pending approvals. */
  List<TaskInfo> infos(List<Task> tasks) {
    List<UUID> waiting =
        tasks.stream()
            .filter(task -> task.state() == TaskState.WAITING_APPROVAL)
            .map(Task::id)
            .toList();
    Map<UUID, Approval> pending =
        waiting.isEmpty()
            ? Map.of()
            : approvals.findByTaskIdInAndState(waiting, ApprovalState.PENDING).stream()
                .collect(Collectors.toMap(Approval::taskId, Function.identity()));
    return tasks.stream()
        .map(task -> {
          Approval approval = pending.get(task.id());
          return info(task, approval == null ? null : approval.toPending());
        })
        .toList();
  }

  PlanInfo plan(Plan plan) {
    List<PlanInfo.Step> planSteps =
        steps.findByPlanIdOrderByIndexAsc(plan.id()).stream()
            .map(step ->
                new PlanInfo.Step(
                    step.index(), step.title(), step.description(), TaskJson.strings(step.files())))
            .toList();
    return new PlanInfo(
        plan.taskId(),
        plan.version(),
        plan.summary(),
        planSteps,
        TaskJson.strings(plan.risks()),
        TaskJson.strings(plan.acceptanceCriteria()),
        plan.createdAt());
  }

  private static TaskInfo info(Task task, TaskInfo.PendingApproval pending) {
    TaskInfo.Failure failure =
        task.state() == TaskState.FAILED
            ? new TaskInfo.Failure(
                task.failureCode(),
                task.failureMessage() == null ? "" : task.failureMessage(),
                Boolean.TRUE.equals(task.failureRecoverable()))
            : null;
    return new TaskInfo(
        task.id(),
        task.projectId(),
        task.request(),
        task.model(),
        task.state(),
        pending,
        new TaskInfo.Progress(task.completedSteps(), task.totalSteps(), task.currentStep()),
        failure,
        task.createdAt(),
        task.updatedAt());
  }
}
