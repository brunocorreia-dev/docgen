package io.github.brunocorreiadev.docgen.backend.reviews;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventRecord;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewException.Reason;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/** The records of reviews: their verdict, their order and the requests nobody answered (D-49). */
class ReviewServiceTest {

  private static final Finding SERIOUS =
      new Finding(
          FindingSource.MODEL,
          FindingCategory.SECURITY,
          FindingSeverity.HIGH,
          "src/Login.java",
          "The password is logged",
          "Remove the line");
  private static final Finding MINOR =
      new Finding(
          FindingSource.MODEL,
          FindingCategory.QUALITY,
          FindingSeverity.LOW,
          null,
          "The name says little",
          null);
  private static final Finding RULE =
      Finding.rule(
          FindingCategory.TESTS, FindingSeverity.HIGH, null, "[DocGen] No verification ran");

  @TempDir Path temp;

  private BackendContext backend;
  private ReviewService reviews;
  private ReviewWorkflow workflow;
  private TaskService tasks;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    open();
    Path repository = Files.createDirectories(temp.resolve("repo"));
    project = backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  private void open() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    reviews = backend.bean(ReviewService.class);
    workflow = backend.bean(ReviewWorkflow.class);
    tasks = backend.bean(TaskService.class);
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  @Test
  void theVerdictComesFromTheFindingsOfTheModel() {
    UUID task = finished(true);

    ReviewInfo approved = review(task, List.of(RULE, MINOR));
    ReviewInfo refused = review(task, List.of(MINOR, RULE, SERIOUS));

    assertThat(approved.verdict()).as("a rule only informs").isEqualTo(ReviewVerdict.APPROVED);
    assertThat(refused.verdict()).isEqualTo(ReviewVerdict.CHANGES_REQUESTED);
    assertThat(refused.number()).isEqualTo(2);
    assertThat(reviews.latest(task).orElseThrow().findings())
        .as("what must be solved comes first")
        .containsExactly(SERIOUS, RULE, MINOR);
    assertThat(reviews.list(task)).extracting(ReviewInfo::number).containsExactly(1, 2);
    EventLog log = backend.bean(EventLog.class);
    assertThat(log.after(0, log.newest(), task, 500))
        .filteredOn(event -> event.type().equals("review.finished"))
        .extracting(EventRecord::payload)
        .hasSize(2)
        .allSatisfy(payload ->
            assertThat(payload.toString())
                .contains("verdict")
                .doesNotContain("password", "The name says little"));
  }

  @Test
  void aFailedReviewKeepsWhatTheRulesFound() {
    UUID task = finished(true);
    ReviewInfo begun = workflow.begin(task, execution(task), "m", false);
    ReviewInfo failed = workflow.fail(begun.id(), "ENGINE_UNAVAILABLE", "no engine", List.of(RULE));

    assertThat(failed.state()).isEqualTo(ReviewState.FAILED);
    assertThat(failed.verdict()).isNull();
    assertThat(failed.findings()).containsExactly(RULE);
    assertThatThrownBy(() -> workflow.finish(begun.id(), "s", List.of(), null))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void onlyAFinishedTaskThatChangedFilesIsReviewedOnRequest() {
    UUID running = tasks.create(project, "Later").id();
    refused(() -> reviews.request(running, "m"), Reason.TASK_NOT_OVER);
    refused(() -> reviews.request(finished(false), "m"), Reason.NOTHING_TO_REVIEW);

    UUID task = finished(true);
    ReviewInfo asked = reviews.request(task, "m");
    assertThat(asked.requested()).isTrue();
    assertThat(asked.executionId()).isEqualTo(execution(task));
    assertThat(workflow.requested(task)).contains(asked);
    refused(() -> reviews.request(task, "m"), Reason.REVIEW_RUNNING);
    refused(() -> reviews.get(task, 2), Reason.REVIEW_NOT_FOUND);

    workflow.interrupted(task);
    assertThat(workflow.requested(task)).isEmpty();
    assertThat(reviews.get(task, 1).failureCode()).isEqualTo(TaskWorkflow.INTERRUPTED);
    assertThat(reviews.request(task, "m").number()).isEqualTo(2);
  }

  @Test
  void aRequestLeftByAPreviousRunIsNotAnsweredByItself() throws IOException {
    UUID task = finished(true);
    reviews.request(task, "m");
    backend.close();
    open();

    ReviewInfo left = reviews.latest(task).orElseThrow();
    assertThat(left.state()).isEqualTo(ReviewState.FAILED);
    assertThat(left.failureCode()).isEqualTo(TaskWorkflow.INTERRUPTED);
  }

  private ReviewInfo review(UUID task, List<Finding> found) {
    ReviewInfo begun = workflow.begin(task, execution(task), "m", false);
    return workflow.finish(begun.id(), "Read it all", found, null);
  }

  private UUID execution(UUID task) {
    return backend.bean(ExecutionService.class).list(task).getLast().id();
  }

  /** A completed task, written straight into the tables: how it got there is tested elsewhere. */
  private UUID finished(boolean changedFiles) {
    UUID task = tasks.create(project, "Do it").id();
    JdbcTemplate jdbc = backend.bean(JdbcTemplate.class);
    jdbc.update("UPDATE task SET state = 'COMPLETED' WHERE id = ?", task);
    UUID execution = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO execution (id, task_id, number, plan_version, state, started_at, finished_at)"
            + " VALUES (?, ?, 1, 1, 'SUCCEEDED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
        execution,
        task);
    if (changedFiles) {
      UUID operation = UUID.randomUUID();
      jdbc.update(
          "INSERT INTO execution_operation (id, execution_id, task_id, number, step_index, kind,"
              + " state, summary, warnings, created_at)"
              + " VALUES (?, ?, ?, 1, 1, 'CHANGE_SET', 'DONE', 's', '[]', CURRENT_TIMESTAMP)",
          operation,
          execution,
          task);
      jdbc.update(
          "INSERT INTO execution_file (id, operation_id, position, path, action, after_text,"
              + " after_sha256, lines_added, lines_removed) VALUES (?, ?, 0, 'a.txt', 'CREATE', 'a', ?, 1, 0)",
          UUID.randomUUID(),
          operation,
          "0".repeat(64));
    }
    return task;
  }

  private static void refused(Runnable request, Reason reason) {
    assertThatThrownBy(request::run)
        .isInstanceOfSatisfying(
            ReviewException.class, e -> assertThat(e.reason()).isEqualTo(reason));
  }
}
