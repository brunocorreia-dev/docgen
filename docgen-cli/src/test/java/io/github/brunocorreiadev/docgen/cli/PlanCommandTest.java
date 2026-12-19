package io.github.brunocorreiadev.docgen.cli;

import static io.github.brunocorreiadev.docgen.cli.TaskCommandTest.code;
import static io.github.brunocorreiadev.docgen.cli.TaskCommandTest.message;
import static io.github.brunocorreiadev.docgen.cli.TaskCommandTest.shortId;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen plan show|approve|reject} on the real Core: the approval is tied to the version the
 * user read, and {@code --yes} never gives it (D-35).
 */
class PlanCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static int projects;

  @TempDir Path workspace;
  private UUID project;

  @BeforeAll
  static void openCore() {
    core = InProcessCore.open(dataDirectory);
    tasks = core.service(TaskService.class);
    workflow = core.service(TaskWorkflow.class);
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  @BeforeEach
  void newProject() throws Exception {
    Path repository = Files.createDirectories(workspace.resolve("repo-" + projects++));
    project =
        core.service(ProjectService.class)
            .create(repository.getFileName().toString(), repository.toString())
            .id();
  }

  private CliRunner cli() {
    return new CliRunner(workspace).sharedCore(core).env("NO_COLOR", "1");
  }

  @Test
  void showPrintsThePlanAndTheCommandsToDecide() throws Exception {
    UUID task = waitingForPlan("Add a health endpoint");
    String id = shortId(task);

    Result text = cli().run("plan", "show", id);

    assertThat(text.exitCode()).isZero();
    assertThat(text.out())
        .contains("Plan v1 for task " + id + " (WAITING_APPROVAL (plan v1))")
        .contains("Expose the state of the service")
        .contains(
            "  1. Add the endpoint", "     Return 200 with the version", "     and the uptime")
        .contains("     Files: src/Health.java, src/HealthTest.java")
        .contains("  2. Document it")
        .contains("  - Clients may cache the answer")
        .contains("  - GET /health answers 200")
        .contains("Approve: docgen plan approve " + id + " --version 1")
        .contains("Reject:  docgen plan reject " + id);

    JsonNode json = JSON.readTree(cli().run("plan", "show", id, "-o", "json").out());
    assertThat(json.get("taskId").asString()).isEqualTo(task.toString());
    assertThat(json.get("version").asInt()).isEqualTo(1);
    assertThat(json.get("steps").get(0).get("index").asInt()).isEqualTo(1);
    assertThat(json.get("steps").get(0).get("files").get(1).asString())
        .isEqualTo("src/HealthTest.java");
    assertThat(json.get("acceptanceCriteria").get(0).asString())
        .isEqualTo("GET /health answers 200");
  }

  @Test
  void aTaskWithoutAPlanHasNothingToShowOrApprove() {
    UUID task = tasks.create(project, "no plan yet").id();

    Result show = cli().run("plan", "show", shortId(task));
    assertThat(show.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(show.err()).contains("no plan yet");

    Result approve = cli().run("plan", "approve", shortId(task), "--version", "1", "-o", "json");
    assertThat(approve.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(code(approve)).isEqualTo("INVALID_STATE");
    assertThat(message(approve)).contains("not waiting for a plan approval", "CREATED");
  }

  @Test
  void approvingTheVersionReadMovesTheTaskOn() throws Exception {
    UUID task = waitingForPlan("approve me");

    Result result = cli().run("plan", "approve", shortId(task), "--version", "1", "-o", "json");

    assertThat(result.exitCode()).as(result.err()).isZero();
    JsonNode json = JSON.readTree(result.out());
    assertThat(json.get("state").asString()).isEqualTo("APPROVED");
    assertThat(json.get("pendingApproval").isNull()).isTrue();
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.APPROVED);
  }

  @Test
  void anOlderVersionApprovesNothingOnceTheRejectedPlanWasReplaced() throws Exception {
    UUID task = waitingForPlan("replan me");
    String id = shortId(task);

    Result missingComment = cli().run("plan", "reject", id);
    assertThat(missingComment.exitCode()).isEqualTo(ExitCodes.USAGE);

    Result reject = cli().run("plan", "reject", id, "--comment", "Split the first step");
    assertThat(reject.exitCode()).as(reject.err()).isZero();
    assertThat(reject.out()).contains("Rejected version 1", "PLANNING");
    assertThat(tasks.transitions(task).getLast().reason()).isEqualTo("Split the first step");

    workflow.submitPlan(task, plan("Second try"));
    Result outdated = cli().run("plan", "approve", id, "--version", "1", "-o", "json");
    assertThat(outdated.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(code(outdated)).isEqualTo("APPROVAL_OUTDATED");
    assertThat(message(outdated)).contains("pending is PLAN v2");
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.WAITING_APPROVAL);

    assertThat(cli().run("plan", "approve", id, "--version", "2").exitCode()).isZero();
  }

  @Test
  void yesNeverApprovesAPlanAndScriptsMustNameTheVersion() throws Exception {
    UUID task = waitingForPlan("guard me");
    String id = shortId(task);

    Result script = cli().run("plan", "approve", id, "--yes");
    assertThat(script.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    assertThat(script.err()).contains("--version", "docgen plan show " + id);
    // At a terminal too: --non-interactive and JSON output leave no one to show the plan to.
    assertThat(cli().terminal(true).run("plan", "approve", id, "--non-interactive").exitCode())
        .isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    assertThat(cli().terminal(true).run("plan", "approve", id, "-o", "json").exitCode())
        .isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    // --yes does not answer the question either: the person's "no" stands.
    Result no = cli().terminal(false).run("plan", "approve", id, "--yes");
    assertThat(no.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    assertThat(no.err()).contains("Not confirmed");

    assertThat(tasks.get(task).state()).isEqualTo(TaskState.WAITING_APPROVAL);
  }

  @Test
  void atATerminalTheCommandShowsThePlanBeforeAsking() throws Exception {
    UUID task = waitingForPlan("show me first");
    List<String> questions = new ArrayList<>();

    Result result =
        cli()
            .terminal(question -> {
              questions.add(question);
              return true;
            })
            .run("plan", "approve", shortId(task));

    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(result.out())
        .contains("Plan v1", "Add the endpoint", "Approved version 1 of the plan", "APPROVED");
    assertThat(result.out().indexOf("Add the endpoint"))
        .isLessThan(result.out().indexOf("Approved version 1"));
    assertThat(questions).containsExactly("Approve version 1 of this plan?");
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.APPROVED);
  }

  @Test
  void planAloneShowsItsUsage() {
    Result result = cli().run("plan");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains("show", "approve", "reject");
  }

  private UUID waitingForPlan(String request) {
    UUID task = tasks.create(project, request).id();
    workflow.advance(task, TaskState.ANALYZING, "analysing");
    workflow.advance(task, TaskState.PLANNING, "planning");
    workflow.submitPlan(task, plan("Expose the state of the service"));
    return task;
  }

  private static PlanDraft plan(String summary) {
    return new PlanDraft(
        summary,
        List.of(
            new PlanDraft.Step(
                "Add the endpoint",
                "Return 200 with the version\nand the uptime",
                List.of("src/Health.java", "src/HealthTest.java")),
            new PlanDraft.Step("Document it", "Describe the endpoint in the README", null)),
        List.of("Clients may cache the answer"),
        List.of("GET /health answers 200"));
  }
}
