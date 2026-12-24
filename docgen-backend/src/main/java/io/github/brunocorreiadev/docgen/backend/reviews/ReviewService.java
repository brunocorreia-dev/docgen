package io.github.brunocorreiadev.docgen.backend.reviews;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewException.Reason;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What a user can do with reviews: read them, and ask for one of a task that is over (D-49). */
@Service
public class ReviewService {

  private final TaskService tasks;
  private final TaskWorkflow workflow;
  private final ExecutionService executions;
  private final ReviewRepository reviews;
  private final ReviewFindingRepository findings;
  private final ReviewWorkflow records;
  private final AuditService audit;
  private final ApplicationEventPublisher events;

  ReviewService(
      TaskService tasks,
      TaskWorkflow workflow,
      ExecutionService executions,
      ReviewRepository reviews,
      ReviewFindingRepository findings,
      ReviewWorkflow records,
      AuditService audit,
      ApplicationEventPublisher events) {
    this.tasks = tasks;
    this.workflow = workflow;
    this.executions = executions;
    this.reviews = reviews;
    this.findings = findings;
    this.records = records;
    this.audit = audit;
    this.events = events;
  }

  /** The reviews of a task, oldest first. */
  @Transactional(readOnly = true)
  public List<ReviewInfo> list(UUID taskId) {
    tasks.get(taskId);
    return infos(reviews.findByTaskIdOrderByNumberAsc(taskId));
  }

  /** The last review of a task, whatever became of it. */
  @Transactional(readOnly = true)
  public Optional<ReviewInfo> latest(UUID taskId) {
    tasks.get(taskId);
    return infos(reviews.findTopByTaskIdOrderByNumberDesc(taskId).stream().toList()).stream()
        .findFirst();
  }

  @Transactional(readOnly = true)
  public ReviewInfo get(UUID taskId, int number) {
    tasks.get(taskId);
    return infos(reviews.findByTaskIdAndNumber(taskId, number).stream().toList()).stream()
        .findFirst()
        .orElseThrow(() ->
            new ReviewException(
                Reason.REVIEW_NOT_FOUND, "task " + taskId + " has no review " + number));
  }

  /**
   * Asks for a review of what a finished task left on disk. The task itself does not change: its
   * end is final for whoever already read it. The Orchestrator takes the request from here once
   * this commits.
   *
   * @param model the model to review with, already checked
   */
  @Transactional
  public ReviewInfo request(UUID taskId, String model) {
    TaskInfo task = tasks.get(taskId);
    if (!workflow.lock(taskId).isFinal()) {
      throw new ReviewException(
          Reason.TASK_NOT_OVER, "the task is " + task.state() + "; it is reviewed at its end");
    }
    ExecutionInfo execution =
        changing(taskId)
            .orElseThrow(
                () -> new ReviewException(Reason.NOTHING_TO_REVIEW, "the task changed no file"));
    if (reviews
        .findTopByTaskIdOrderByNumberDesc(taskId)
        .filter(last -> last.state() == ReviewState.RUNNING)
        .isPresent()) {
      throw new ReviewException(Reason.REVIEW_RUNNING, "a review of the task is already running");
    }
    ReviewInfo review = records.begin(taskId, execution.id(), model, true);
    audit.record(
        Actor.USER,
        "REVIEW_REQUESTED",
        task.projectId(),
        taskId,
        Map.of("review", review.number()));
    events.publishEvent(new ReviewRequested(taskId, review.id()));
    return review;
  }

  /** The last execution of the task that wrote or deleted something. */
  private Optional<ExecutionInfo> changing(UUID taskId) {
    List<UUID> changed =
        executions.operations(taskId).stream()
            .filter(operation ->
                operation.status() == OperationStatus.DONE && !operation.files().isEmpty())
            .map(OperationInfo::executionId)
            .toList();
    return executions.list(taskId).reversed().stream()
        .filter(execution -> changed.contains(execution.id()))
        .findFirst();
  }

  private List<ReviewInfo> infos(List<Review> found) {
    if (found.isEmpty()) {
      return List.of();
    }
    Map<UUID, List<Finding>> byReview =
        findings
            .findByReviewIdInOrderByPositionAsc(found.stream().map(Review::id).toList())
            .stream()
            .collect(
                Collectors.groupingBy(
                    ReviewFinding::reviewId,
                    Collectors.mapping(ReviewFinding::toFinding, Collectors.toList())));
    return found.stream()
        .map(review -> review.toInfo(byReview.getOrDefault(review.id(), List.of())))
        .toList();
  }
}
