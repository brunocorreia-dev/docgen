package io.github.brunocorreiadev.docgen.backend.tasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/** What a user does with tasks, on the real backend and its H2 file database. */
class TaskServiceTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static AuditService audit;
  private static JdbcTemplate jdbc;
  private static int projects;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    tasks = backend.bean(TaskService.class);
    workflow = backend.bean(TaskWorkflow.class);
    audit = backend.bean(AuditService.class);
    jdbc = backend.bean(JdbcTemplate.class);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void aNewTaskStartsInCreatedWithItsHistoryAndAuditRecord() throws IOException {
    UUID project = newProject();

    TaskInfo task = tasks.create(project, "Implement JWT authentication\nwith refresh tokens");

    assertThat(task.state()).isEqualTo(TaskState.CREATED);
    assertThat(task.projectId()).isEqualTo(project);
    assertThat(task.pendingApproval()).isNull();
    assertThat(task.failure()).isNull();
    assertThat(task.progress()).isEqualTo(new TaskInfo.Progress(0, null, null));
    assertThat(tasks.get(task.id())).isEqualTo(task);
    assertThat(tasks.transitions(task.id()))
        .singleElement()
        .satisfies(t -> {
          assertThat(t.from()).isNull();
          assertThat(t.to()).isEqualTo(TaskState.CREATED);
          assertThat(t.actor()).isEqualTo(Actor.USER);
        });
    assertThat(audit.forTask(task.id()))
        .singleElement()
        .satisfies(event -> {
          assertThat(event.action()).isEqualTo("TASK_CREATED");
          assertThat(event.projectId()).isEqualTo(project);
          // The audit keeps the size of the request, not a second copy of it.
          assertThat(event.detail()).doesNotContainValue(task.request());
        });
  }

  @Test
  void aTaskNeedsAKnownProjectAndACleanRequest() throws IOException {
    UUID project = newProject();

    assertThatThrownBy(() -> tasks.create(UUID.randomUUID(), "Do it"))
        .isInstanceOfSatisfying(
            WorkspaceException.class,
            e -> assertThat(e.reason()).isEqualTo(WorkspaceException.Reason.PROJECT_NOT_FOUND));
    refused(() -> tasks.create(project, "  \n "), Reason.INVALID_INPUT);
    refused(() -> tasks.create(project, "x".repeat(8001)), Reason.INVALID_INPUT);
    refused(() -> tasks.create(project, "clear \u001b[2J the screen"), Reason.INVALID_INPUT);
    refused(() -> tasks.create(project, "reads \u202e backwards"), Reason.INVALID_INPUT);
    assertThat(tasks.create(project, "x".repeat(8000)).request()).hasSize(8000);
    assertThat(tasks.list(TaskQuery.firstPage().withProject(project)).items()).hasSize(1);
  }

  @Test
  void pagesListEveryTaskOnceEvenWhenTheyShareAnInstant() throws IOException {
    UUID project = newProject();
    List<UUID> created = new ArrayList<>();
    for (int i = 0; i < 7; i++) {
      created.add(tasks.create(project, "task " + i).id());
    }
    // Same creation instant for all: only the id can order them, and paging must still be exact.
    jdbc.update(
        "UPDATE task SET created_at = ? WHERE project_id = ?",
        java.sql.Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")),
        project);

    for (boolean descending : new boolean[] {true, false}) {
      TaskQuery query =
          TaskQuery.firstPage()
              .withProject(project)
              .withOrder(TaskQuery.Sort.CREATED_AT, descending)
              .withLimit(3);
      List<UUID> seen = new ArrayList<>();
      int pages = 0;
      String cursor = null;
      do {
        TaskPage page = tasks.list(query.after(cursor));
        page.items().forEach(item -> seen.add(item.id()));
        cursor = page.nextCursor();
        pages++;
      } while (cursor != null);

      assertThat(pages).isEqualTo(3);
      assertThat(seen).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(created);
      assertThat(seen)
          .as("ordered by id when instants tie")
          .isEqualTo(
              jdbc.queryForList(
                  "SELECT id FROM task WHERE project_id = ? ORDER BY id "
                      + (descending ? "DESC" : "ASC"),
                  UUID.class,
                  project));
    }
  }

  @Test
  void listsFilterByProjectAndState() throws IOException {
    UUID project = newProject();
    UUID other = newProject();
    UUID cancelled = tasks.create(project, "one").id();
    UUID open = tasks.create(project, "two").id();
    tasks.create(other, "three");
    tasks.cancel(cancelled);

    TaskQuery mine = TaskQuery.firstPage().withProject(project);
    assertThat(tasks.list(mine).items()).extracting(TaskInfo::id).containsExactly(open, cancelled);
    assertThat(tasks.list(mine.withStates(Set.of(TaskState.CANCELLED))).items())
        .extracting(TaskInfo::id)
        .containsExactly(cancelled);
    assertThat(tasks.list(mine.withStates(Set.of(TaskState.CREATED, TaskState.FAILED))).items())
        .extracting(TaskInfo::id)
        .containsExactly(open);
    assertThat(tasks.list(mine.withOrder(TaskQuery.Sort.UPDATED_AT, true)).items())
        .extracting(TaskInfo::id)
        .as("the cancelled task changed last")
        .containsExactly(cancelled, open);
  }

  @Test
  void theIdPrefixFilterCombinesWithTheOthers() throws IOException {
    UUID project = newProject();
    UUID task = tasks.create(project, "find me").id();
    UUID other = tasks.create(newProject(), "not me").id();
    String start = task.toString().substring(0, 6);

    TaskQuery byId = TaskQuery.firstPage().withIdPrefix(start.toUpperCase(Locale.ROOT));
    assertThat(byId.idPrefix()).isEqualTo(start);
    assertThat(tasks.list(byId).items())
        .extracting(TaskInfo::id)
        .contains(task)
        .doesNotContain(other);
    assertThat(tasks.list(byId.withProject(project)).items())
        .extracting(TaskInfo::id)
        .containsExactly(task);
    assertThat(tasks.list(byId.withStates(Set.of(TaskState.CANCELLED))).items()).isEmpty();
    // The canonical form, dashes included, is a prefix too.
    assertThat(tasks.list(TaskQuery.firstPage().withIdPrefix(task.toString())).items())
        .extracting(TaskInfo::id)
        .containsExactly(task);
    refused(() -> TaskQuery.firstPage().withIdPrefix("%"), Reason.INVALID_INPUT);
    refused(() -> TaskQuery.firstPage().withIdPrefix(" "), Reason.INVALID_INPUT);
    refused(() -> TaskQuery.firstPage().withIdPrefix(task + "0"), Reason.INVALID_INPUT);
  }

  @Test
  void aCursorOnlyWorksForTheOrderItWasMadeFor() throws IOException {
    UUID project = newProject();
    tasks.create(project, "one");
    tasks.create(project, "two");
    TaskQuery query = TaskQuery.firstPage().withProject(project).withLimit(1);
    String cursor = tasks.list(query).nextCursor();
    assertThat(cursor).isNotNull().hasSizeLessThanOrEqualTo(TaskCursor.MAX_LENGTH);

    refused(
        () -> tasks.list(query.withOrder(TaskQuery.Sort.CREATED_AT, false).after(cursor)),
        Reason.INVALID_INPUT);
    refused(
        () -> tasks.list(query.withOrder(TaskQuery.Sort.UPDATED_AT, true).after(cursor)),
        Reason.INVALID_INPUT);
    refused(() -> tasks.list(query.after("not-a-cursor")), Reason.INVALID_INPUT);
    refused(() -> tasks.list(query.after("x".repeat(201))), Reason.INVALID_INPUT);
    refused(() -> TaskQuery.firstPage().withLimit(0), Reason.INVALID_INPUT);
    refused(() -> TaskQuery.firstPage().withLimit(101), Reason.INVALID_INPUT);
  }

  @Test
  void unknownTasksAndMissingPlansAreNotFound() throws IOException {
    UUID task = tasks.create(newProject(), "plan me").id();

    refused(() -> tasks.get(UUID.randomUUID()), Reason.TASK_NOT_FOUND);
    refused(() -> tasks.cancel(UUID.randomUUID()), Reason.TASK_NOT_FOUND);
    refused(() -> tasks.plan(task), Reason.PLAN_NOT_FOUND);
  }

  @Test
  void aShortIdFindsItsTaskInAnyCaseAndNeverActsAsAWildcard() throws IOException {
    UUID project = newProject();
    TaskInfo task = tasks.create(project, "find me by my short id");
    String id = task.id().toString();

    assertThat(tasks.findByIdPrefix(id.substring(0, 8), 10)).containsExactly(task);
    assertThat(tasks.findByIdPrefix(id.substring(0, 8).toUpperCase(Locale.ROOT), 10))
        .containsExactly(task);
    assertThat(tasks.findByIdPrefix(id, 10)).containsExactly(task);
    // Every task id starts with one of 16 hex digits: a one-character prefix matches them all,
    // and max caps the answer.
    tasks.create(project, "a second task");
    tasks.create(project, "a third task");
    long all = jdbc.queryForObject("SELECT COUNT(*) FROM task", Long.class);
    long matches =
        "0123456789abcdef"
            .chars()
            .mapToLong(c -> tasks.findByIdPrefix(Character.toString(c), 100).size())
            .sum();
    assertThat(matches).isEqualTo(all);
    assertThat(tasks.findByIdPrefix(id.substring(0, 1), 1)).hasSize(1);
    // LIKE wildcards and other text are refused, not passed to the query.
    refused(() -> tasks.findByIdPrefix("%", 10), Reason.INVALID_INPUT);
    refused(() -> tasks.findByIdPrefix("_", 10), Reason.INVALID_INPUT);
    refused(() -> tasks.findByIdPrefix("", 10), Reason.INVALID_INPUT);
    refused(() -> tasks.findByIdPrefix("not-an-id", 10), Reason.INVALID_INPUT);
    refused(() -> tasks.findByIdPrefix(id + "0", 10), Reason.INVALID_INPUT);
  }

  @Test
  void approvingNamesThePlanVersionTheUserSaw() throws IOException {
    UUID task = waitingForPlan(newProject());
    TaskInfo waiting = tasks.get(task);
    assertThat(waiting.state()).isEqualTo(TaskState.WAITING_APPROVAL);
    assertThat(waiting.pendingApproval().kind()).isEqualTo(ApprovalKind.PLAN);
    assertThat(waiting.pendingApproval().version()).isOne();
    assertThat(waiting.progress().totalSteps()).isEqualTo(2);

    refused(() -> tasks.approve(task, ApprovalKind.PLAN, 2), Reason.APPROVAL_OUTDATED);
    refused(() -> tasks.approve(task, ApprovalKind.OPERATION, 1), Reason.APPROVAL_OUTDATED);
    TaskInfo approved = tasks.approve(task, ApprovalKind.PLAN, 1);

    assertThat(approved.state()).isEqualTo(TaskState.APPROVED);
    assertThat(approved.pendingApproval()).isNull();
    assertThat(approvalStates(task)).containsExactly("APPROVED");
    assertThat(actions(task)).endsWith("PLAN_SUBMITTED", "APPROVAL_GRANTED");
    refused(() -> tasks.approve(task, ApprovalKind.PLAN, 1), Reason.INVALID_STATE);
  }

  @Test
  void aRejectedPlanGoesBackToPlanningAndTheNextVersionNeedsItsOwnApproval() throws IOException {
    UUID task = waitingForPlan(newProject());

    refused(() -> tasks.reject(task, ApprovalKind.PLAN, 1, " "), Reason.INVALID_INPUT);
    TaskInfo rejected = tasks.reject(task, ApprovalKind.PLAN, 1, "Use the existing filter chain");

    assertThat(rejected.state()).isEqualTo(TaskState.PLANNING);
    assertThat(tasks.transitions(task).getLast().reason())
        .isEqualTo("Use the existing filter chain");
    workflow.submitPlan(task, plan("src/Security.java"));
    assertThat(tasks.plan(task).version()).isEqualTo(2);
    assertThat(tasks.get(task).pendingApproval().version()).isEqualTo(2);
    refused(() -> tasks.approve(task, ApprovalKind.PLAN, 1), Reason.APPROVAL_OUTDATED);
    assertThat(tasks.approve(task, ApprovalKind.PLAN, 2).state()).isEqualTo(TaskState.APPROVED);
    assertThat(approvalStates(task)).containsExactly("REJECTED", "APPROVED");
    assertThat(actions(task)).contains("APPROVAL_REJECTED");
  }

  @Test
  void cancellingWithdrawsThePendingApprovalAndIsFinal() throws IOException {
    UUID task = waitingForPlan(newProject());

    TaskInfo cancelled = tasks.cancel(task);

    assertThat(cancelled.state()).isEqualTo(TaskState.CANCELLED);
    assertThat(cancelled.pendingApproval()).isNull();
    assertThat(approvalStates(task)).containsExactly("WITHDRAWN");
    assertThat(actions(task)).endsWith("TASK_CANCELLED");
    refused(() -> tasks.cancel(task), Reason.INVALID_STATE);
    refused(() -> tasks.approve(task, ApprovalKind.PLAN, 1), Reason.INVALID_STATE);
    refused(() -> tasks.resume(task), Reason.INVALID_STATE);
  }

  @Test
  void theHistoryNamesWhoMovedTheTask() throws IOException {
    UUID task = waitingForPlan(newProject());
    tasks.approve(task, ApprovalKind.PLAN, 1);

    assertThat(tasks.transitions(task))
        .extracting(TaskTransitionInfo::to, TaskTransitionInfo::actor)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(TaskState.CREATED, Actor.USER),
            org.assertj.core.groups.Tuple.tuple(TaskState.ANALYZING, Actor.AGENT),
            org.assertj.core.groups.Tuple.tuple(TaskState.PLANNING, Actor.AGENT),
            org.assertj.core.groups.Tuple.tuple(TaskState.WAITING_APPROVAL, Actor.AGENT),
            org.assertj.core.groups.Tuple.tuple(TaskState.APPROVED, Actor.USER));
  }

  static PlanDraft plan(String... files) {
    return new PlanDraft(
        "Add the endpoint",
        List.of(
            new PlanDraft.Step("Write the controller", "GET /health answers 200", List.of(files)),
            new PlanDraft.Step("Test it", "An integration test calls it", List.of())),
        List.of("None known"),
        List.of("GET /health answers 200"));
  }

  private static UUID waitingForPlan(UUID project) {
    UUID task = tasks.create(project, "Add a health endpoint").id();
    workflow.advance(task, TaskState.ANALYZING, "analysing");
    workflow.advance(task, TaskState.PLANNING, "planning");
    workflow.submitPlan(task, plan("src/Health.java"));
    return task;
  }

  private static UUID newProject() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo-" + projects++));
    return backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  private static List<String> approvalStates(UUID task) {
    return jdbc.queryForList(
        "SELECT state FROM approval WHERE task_id = ? ORDER BY requested_at, subject_version",
        String.class,
        task);
  }

  private static List<String> actions(UUID task) {
    return audit.forTask(task).stream().map(AuditEventInfo::action).toList();
  }

  static void refused(ThrowingCallable call, Reason reason) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(TaskException.class, e -> assertThat(e.reason()).isEqualTo(reason));
  }
}
