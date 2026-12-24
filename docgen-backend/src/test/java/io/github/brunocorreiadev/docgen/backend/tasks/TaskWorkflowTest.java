package io.github.brunocorreiadev.docgen.backend.tasks;

import static io.github.brunocorreiadev.docgen.backend.tasks.TaskServiceTest.plan;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskServiceTest.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The hooks the Orchestrator (B7) drives a task with. What they receive comes from models, so most
 * tests here are about what they refuse.
 */
class TaskWorkflowTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static AuditService audit;
  private static JdbcTemplate jdbc;
  private static UUID project;

  @BeforeAll
  static void start() throws IOException {
    // Two correction rounds, so the limit test stays short.
    backend = BackendContext.start(temp.resolve("data"), "--docgen.tasks.max-corrections=2");
    tasks = backend.bean(TaskService.class);
    workflow = backend.bean(TaskWorkflow.class);
    audit = backend.bean(AuditService.class);
    jdbc = backend.bean(JdbcTemplate.class);
    Path repository = Files.createDirectories(temp.resolve("repo"));
    project = backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void anAgentCannotApproveCancelOrSkipStates() {
    UUID task = tasks.create(project, "go").id();

    for (TaskState own :
        List.of(
            TaskState.WAITING_APPROVAL,
            TaskState.APPROVED,
            TaskState.CANCELLED,
            TaskState.FAILED)) {
      assertThatThrownBy(() -> workflow.advance(task, own, null))
          .isInstanceOf(IllegalArgumentException.class);
    }
    refused(() -> workflow.advance(task, TaskState.EXECUTING, null), Reason.INVALID_STATE);
    refused(() -> workflow.advance(task, TaskState.COMPLETED, null), Reason.INVALID_STATE);
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.CREATED);
  }

  @Test
  void onlyTheUserMovesATaskOutOfWaitingApproval() {
    UUID task = planning();
    workflow.submitPlan(task, plan());

    refused(() -> workflow.advance(task, TaskState.PLANNING, "replan"), Reason.INVALID_STATE);
    refused(() -> workflow.advance(task, TaskState.EXECUTING, "go"), Reason.INVALID_STATE);
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.WAITING_APPROVAL);
  }

  @Test
  void aCancelledTaskStopsTheAgentAtItsNextMove() {
    UUID task = executing();
    tasks.cancel(task);

    refused(() -> workflow.advance(task, TaskState.VALIDATING, null), Reason.INVALID_STATE);
    refused(() -> workflow.startStep(task, "step"), Reason.INVALID_STATE);
    refused(
        () -> workflow.checkpoint(task, new CheckpointDraft("s1", 1, null, null)),
        Reason.INVALID_STATE);
    refused(
        () -> workflow.fail(task, "ENGINE_UNAVAILABLE", "down", true, Actor.SYSTEM),
        Reason.INVALID_STATE);
  }

  @Test
  void tooManyCorrectionRoundsStopTheTaskUntilTheUserAsksForMore() {
    UUID task = executing();
    workflow.checkpoint(task, new CheckpointDraft("step-1", 1, Map.of(), Map.of()));
    for (int round = 1; round <= 2; round++) {
      workflow.advance(task, TaskState.VALIDATING, "tests");
      assertThat(workflow.advance(task, TaskState.EXECUTING, "fix " + round).state())
          .isEqualTo(TaskState.EXECUTING);
    }
    workflow.advance(task, TaskState.VALIDATING, "tests");
    workflow.advance(task, TaskState.REVIEWING, "review");

    TaskInfo failed = workflow.advance(task, TaskState.EXECUTING, "fix 3");

    assertThat(failed.state()).isEqualTo(TaskState.FAILED);
    assertThat(failed.failure())
        .isEqualTo(
            new TaskInfo.Failure(
                TaskWorkflow.ITERATION_LIMIT, "more than 2 correction rounds", true));
    assertThat(tasks.transitions(task).getLast().actor()).isEqualTo(Actor.SYSTEM);
    assertThat(actions(task)).endsWith("TASK_FAILED");

    assertThat(tasks.resume(task).state()).isEqualTo(TaskState.EXECUTING);
    assertThat(workflow.correctionsLeft(task)).as("a resume is no way around it").isZero();
    workflow.fail(task, TaskWorkflow.VALIDATION_FAILED, "tests", true, Actor.SYSTEM);
    assertThat(tasks.debug(task).state()).isEqualTo(TaskState.EXECUTING);
    assertThat(workflow.correctionsLeft(task)).as("the user asked for more").isEqualTo(2);
    assertThat(actions(task)).endsWith("TASK_DEBUGGED", "TASK_RESUMED");
  }

  @Test
  void onlyATaskWithAFailedVerificationIsDebugged() {
    UUID task = executing();
    refused(() -> tasks.debug(task), Reason.INVALID_STATE);
    workflow.fail(task, "ENGINE_UNAVAILABLE", "down", true, Actor.SYSTEM);
    refused(() -> tasks.debug(task), Reason.INVALID_STATE);
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.FAILED);
  }

  @Test
  void aPlanFromAModelIsCheckedBeforeAnythingIsStored() {
    UUID task = planning();

    refused(() -> workflow.submitPlan(task, plan("../outside.txt")), Reason.INVALID_INPUT);
    refused(() -> workflow.submitPlan(task, plan("/etc/passwd")), Reason.INVALID_INPUT);
    refused(() -> workflow.submitPlan(task, plan("C:\\Windows\\win.ini")), Reason.INVALID_INPUT);
    refused(() -> workflow.submitPlan(task, plan("src/a\u0000.java")), Reason.INVALID_INPUT);
    refused(
        () ->
            workflow.submitPlan(
                task,
                new PlanDraft(
                    "s",
                    List.of(new PlanDraft.Step("title\u001b[31m", "d", List.of())),
                    null,
                    null)),
        Reason.INVALID_INPUT);
    refused(
        () -> workflow.submitPlan(task, new PlanDraft("s", List.of(), null, null)),
        Reason.INVALID_INPUT);
    refused(
        () ->
            workflow.submitPlan(
                task,
                new PlanDraft(
                    "s",
                    List.of(new PlanDraft.Step("t", "d", List.of())),
                    java.util.Collections.nCopies(51, "risk"),
                    null)),
        Reason.INVALID_INPUT);

    assertThat(tasks.get(task).state()).isEqualTo(TaskState.PLANNING);
    refused(() -> tasks.plan(task), Reason.PLAN_NOT_FOUND);
  }

  @Test
  void aStoredPlanUsesForwardSlashesAndKeepsItsOrder() {
    UUID task = planning();

    PlanInfo stored = workflow.submitPlan(task, plan("src\\main\\App.java", "src/main/App.java"));

    assertThat(stored).isEqualTo(tasks.plan(task));
    assertThat(stored.version()).isOne();
    assertThat(stored.steps()).extracting(PlanInfo.Step::index).containsExactly(1, 2);
    assertThat(stored.steps().getFirst().files()).containsExactly("src/main/App.java");
    assertThat(stored.risks()).containsExactly("None known");
    assertThat(stored.acceptanceCriteria()).containsExactly("GET /health answers 200");
  }

  @Test
  void anOperationApprovalPausesExecutionUntilTheUserDecides() {
    UUID task = executing();

    workflow.requestOperationApproval(task, 1, "Delete src/Legacy.java");
    TaskInfo waiting = tasks.get(task);
    assertThat(waiting.state()).isEqualTo(TaskState.WAITING_APPROVAL);
    assertThat(waiting.pendingApproval().kind()).isEqualTo(ApprovalKind.OPERATION);
    assertThat(tasks.transitions(task).getLast().reason()).isEqualTo("Delete src/Legacy.java");
    refused(() -> tasks.approve(task, ApprovalKind.PLAN, 1), Reason.APPROVAL_OUTDATED);
    assertThat(tasks.approve(task, ApprovalKind.OPERATION, 1).state())
        .isEqualTo(TaskState.EXECUTING);

    refused(() -> workflow.requestOperationApproval(task, 1, "Again"), Reason.INVALID_INPUT);
    // The numbers are the operations', and one that needed no approval leaves a gap.
    workflow.requestOperationApproval(task, 3, "Run mvn verify");
    assertThat(tasks.reject(task, ApprovalKind.OPERATION, 3, "Not now").state())
        .isEqualTo(TaskState.EXECUTING);
    assertThat(actions(task))
        .containsSubsequence(
            "APPROVAL_REQUESTED", "APPROVAL_GRANTED", "APPROVAL_REQUESTED", "APPROVAL_REJECTED");
  }

  @Test
  void progressAndCheckpointsAreRecordedOnlyWhileWorking() {
    UUID task = executing();

    assertThat(workflow.startStep(task, "Write the controller").progress().currentStep())
        .isEqualTo("Write the controller");
    Map<String, String> files = new HashMap<>();
    files.put("src\\Health.java", "a".repeat(64));
    files.put("src/Old.java", null);
    int sequence =
        workflow.checkpoint(task, new CheckpointDraft("step-1", 1, Map.of("ok", true), files));

    assertThat(sequence).isOne();
    TaskInfo after = tasks.get(task);
    assertThat(after.progress()).isEqualTo(new TaskInfo.Progress(1, 2, null));
    assertThat(
            jdbc.queryForObject(
                "SELECT touched_files FROM task_checkpoint WHERE task_id = ?", String.class, task))
        .contains("\"src/Health.java\"")
        .contains("\"src/Old.java\":null");

    refused(
        () ->
            workflow.checkpoint(
                task, new CheckpointDraft("s", 1, null, Map.of("a.txt", "NOT-A-HASH"))),
        Reason.INVALID_INPUT);
    refused(
        () ->
            workflow.checkpoint(
                task, new CheckpointDraft("s", 1, null, Map.of("../a.txt", "a".repeat(64)))),
        Reason.INVALID_INPUT);
    refused(
        () -> workflow.checkpoint(task, new CheckpointDraft("s", 3, null, null)),
        Reason.INVALID_INPUT);
    workflow.requestOperationApproval(task, 1, "Delete src/Old.java");
    refused(() -> workflow.startStep(task, "sneak"), Reason.INVALID_STATE);
  }

  @Test
  void aFailureWithdrawsThePendingApprovalAndKeepsAReadableMessage() {
    UUID task = executing();
    workflow.requestOperationApproval(task, 1, "Delete a file");

    TaskInfo failed =
        workflow.fail(task, "ENGINE_UNAVAILABLE", "engine \u001b[2Jdown", true, Actor.SYSTEM);

    assertThat(failed.state()).isEqualTo(TaskState.FAILED);
    assertThat(failed.pendingApproval()).isNull();
    assertThat(failed.failure().message()).isEqualTo("engine \uFFFD[2Jdown");
    assertThat(failed.failure().recoverable()).isTrue();
    assertThat(
            jdbc.queryForList(
                "SELECT state FROM approval WHERE task_id = ? AND kind = 'OPERATION'",
                String.class,
                task))
        .containsExactly("WITHDRAWN");
    assertThatThrownBy(() -> workflow.fail(task, "lower-case", "m", true, Actor.SYSTEM))
        .isInstanceOf(TaskException.class);
  }

  private static UUID planning() {
    UUID task = tasks.create(project, "Add a health endpoint").id();
    workflow.advance(task, TaskState.ANALYZING, null);
    workflow.advance(task, TaskState.PLANNING, null);
    return task;
  }

  private static UUID executing() {
    UUID task = planning();
    workflow.submitPlan(task, plan("src/Health.java"));
    tasks.approve(task, ApprovalKind.PLAN, 1);
    tasks.startExecution(task);
    return task;
  }

  private static List<String> actions(UUID task) {
    return audit.forTask(task).stream().map(AuditEventInfo::action).toList();
  }
}
