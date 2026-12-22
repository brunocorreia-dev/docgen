package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import java.time.Clock;
import java.time.Instant;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * The one place a task changes state: it applies the change to the entity, appends the row to
 * {@code task_transition} and publishes {@link TaskTransitioned}, all in the caller's transaction
 * (target architecture §5.2, "Auditoria"). A transition that rolls back leaves no history row and
 * no event behind.
 */
@Component
class TaskTransitions {

  private final TaskTransitionRepository history;
  private final ApprovalRepository approvals;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  TaskTransitions(
      TaskTransitionRepository history,
      ApprovalRepository approvals,
      ApplicationEventPublisher events,
      Clock clock) {
    this.history = history;
    this.approvals = approvals;
    this.events = events;
    this.clock = clock;
  }

  Instant now() {
    return clock.instant();
  }

  /** Records the creation of {@code task}, already in {@code CREATED}. */
  void created(Task task, Actor actor) {
    record(task, null, actor, null);
  }

  void move(Task task, TaskState next, Actor actor, String reason) {
    TaskState from = task.state();
    task.moveTo(next, now());
    record(task, from, actor, reason);
  }

  void fail(Task task, String code, String message, boolean recoverable, Actor actor) {
    TaskState from = task.state();
    task.fail(code, message, recoverable, now());
    record(task, from, actor, message);
  }

  /** Records a resume that {@code task} has already applied (FAILED → checkpoint state). */
  void resumed(Task task, Actor actor, String reason) {
    record(task, TaskState.FAILED, actor, reason);
  }

  /** Takes a decision on an approval and tells whoever prepared what it is about. */
  void decide(Approval approval, ApprovalState decision, Actor by, String comment) {
    approval.decide(decision, by, comment, now());
    events.publishEvent(
        new ApprovalDecided(
            approval.taskId(), approval.kind(), approval.subjectVersion(), decision, comment));
  }

  /** Withdraws the pending approval of {@code task}, if any (cancel and failure). */
  void withdrawPending(Task task, Actor actor) {
    approvals
        .findByTaskIdAndState(task.id(), ApprovalState.PENDING)
        .ifPresent(approval -> decide(approval, ApprovalState.WITHDRAWN, actor, null));
  }

  private void record(Task task, TaskState from, Actor actor, String reason) {
    int sequence =
        history
                .findTopByTaskIdOrderBySequenceDesc(task.id())
                .map(TaskTransition::sequence)
                .orElse(0)
            + 1;
    String stored = TaskText.truncate(reason, TaskService.MAX_COMMENT_LENGTH);
    Instant at = task.updatedAt();
    history.save(new TaskTransition(task.id(), sequence, from, task.state(), stored, actor, at));
    events.publishEvent(
        new TaskTransitioned(task.id(), task.projectId(), from, task.state(), actor, stored, at));
  }
}
