package io.github.brunocorreiadev.docgen.backend.reviews;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventType;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The records of a review as the Orchestrator carries it out. Users never reach this class; they
 * use {@link ReviewService}.
 */
@Service
public class ReviewWorkflow {

  public static final int MAX_SUMMARY_LENGTH = 4000;
  static final int MAX_FAILURE_LENGTH = 2000;

  private static final Comparator<Finding> MOST_SERIOUS_FIRST =
      Comparator.comparing((Finding finding) -> !finding.mustBeSolved())
          .thenComparing(Finding::severity)
          .thenComparing(Finding::category);

  private final TaskService tasks;
  private final TaskWorkflow workflow;
  private final ReviewRepository reviews;
  private final ReviewFindingRepository findings;
  private final AuditService audit;
  private final EventLog events;
  private final Clock clock;

  ReviewWorkflow(
      TaskService tasks,
      TaskWorkflow workflow,
      ReviewRepository reviews,
      ReviewFindingRepository findings,
      AuditService audit,
      EventLog events,
      Clock clock) {
    this.tasks = tasks;
    this.workflow = workflow;
    this.reviews = reviews;
    this.findings = findings;
    this.audit = audit;
    this.events = events;
    this.clock = clock;
  }

  /** Records that a review of an execution begins. */
  @Transactional
  public ReviewInfo begin(UUID taskId, UUID executionId, String model, boolean requested) {
    workflow.lock(taskId); // One number at a time.
    int number = reviews.findTopByTaskIdOrderByNumberDesc(taskId).map(Review::number).orElse(0) + 1;
    return reviews
        .save(new Review(taskId, executionId, number, requested, model, clock.instant()))
        .toInfo(List.of());
  }

  /** The request of the user nobody has answered yet. */
  @Transactional(readOnly = true)
  public Optional<ReviewInfo> requested(UUID taskId) {
    return reviews
        .findTopByTaskIdAndStateAndRequestedTrueOrderByNumberAsc(taskId, ReviewState.RUNNING)
        .map(review -> review.toInfo(List.of()));
  }

  /**
   * Records a finished review, with the verdict its findings add up to.
   *
   * @param summary written by the model
   * @param contentSha256 the content of the project it looked at, or null when it is not known
   */
  @Transactional
  public ReviewInfo finish(
      UUID reviewId, String summary, List<Finding> found, String contentSha256) {
    Review review = running(reviewId);
    List<Finding> sorted = save(review, found);
    review.done(
        ReviewVerdict.of(sorted),
        TaskText.clean(summary, MAX_SUMMARY_LENGTH),
        contentSha256,
        clock.instant());
    return finished(review.toInfo(sorted));
  }

  /**
   * Records that the model did not get there.
   *
   * @param found what the rules of DocGen found, which needs no model
   */
  @Transactional
  public ReviewInfo fail(UUID reviewId, String code, String message, List<Finding> found) {
    Review review = running(reviewId);
    List<Finding> sorted = save(review, found);
    review.fail(code, TaskText.clean(message, MAX_FAILURE_LENGTH), clock.instant());
    return finished(review.toInfo(sorted));
  }

  /** Ends the reviews of a task nobody works on any more. */
  @Transactional
  public void interrupted(UUID taskId) {
    reviews.findByTaskIdOrderByNumberAsc(taskId).stream()
        .filter(review -> review.state() == ReviewState.RUNNING)
        .forEach(this::interrupt);
  }

  /** At startup, ends the ones a previous run of DocGen left behind; the user may ask again. */
  @Transactional
  public int failInterrupted() {
    List<Review> left = reviews.findByState(ReviewState.RUNNING);
    left.forEach(this::interrupt);
    return left.size();
  }

  private void interrupt(Review review) {
    review.fail(
        TaskWorkflow.INTERRUPTED, "DocGen stopped before the review was over", clock.instant());
    finished(review.toInfo(List.of()));
  }

  private Review running(UUID reviewId) {
    Review review = reviews.findById(reviewId).orElseThrow();
    if (review.state() != ReviewState.RUNNING) {
      throw new IllegalStateException("Review " + review.number() + " is " + review.state());
    }
    return review;
  }

  private List<Finding> save(Review review, List<Finding> found) {
    List<Finding> sorted = new ArrayList<>(found);
    sorted.sort(MOST_SERIOUS_FIRST);
    int position = 0;
    for (Finding finding : sorted) {
      findings.save(new ReviewFinding(review.id(), position++, finding));
    }
    return sorted;
  }

  /** Tells it is over: without the findings, which are read through {@link ReviewService}. */
  private ReviewInfo finished(ReviewInfo review) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("review", review.number());
    payload.put("state", review.state().name());
    if (review.verdict() != null) {
      payload.put("verdict", review.verdict().name());
    }
    payload.put("findings", review.findings().size());
    events.append(EventType.REVIEW_FINISHED, review.taskId(), review.executionId(), payload);
    TaskInfo task = tasks.get(review.taskId());
    audit.record(Actor.AGENT, "REVIEW_FINISHED", task.projectId(), task.id(), payload);
    return review;
  }
}
