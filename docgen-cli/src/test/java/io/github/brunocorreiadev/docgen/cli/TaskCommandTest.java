package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.CheckpointDraft;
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
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen task list|show|history|cancel|resume} on the real Core. One Core for the class;
 * every test has its own project, so lists are filtered with {@code --project}.
 */
@Timeout(120) // A task nobody works on is followed for ever.
class TaskCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static int projects;

  @TempDir Path workspace;
  private Path repository;
  private String projectName;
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
    projectName = "shop-" + projects++;
    repository = Files.createDirectories(workspace.resolve(projectName));
    project = core.service(ProjectService.class).create(projectName, repository.toString()).id();
  }

  private CliRunner cli() {
    return new CliRunner(workspace).sharedCore(core);
  }

  @Test
  void theReportOfATaskWithoutAPlanSaysSoAndLeavesSecretsOut() throws Exception {
    String request = "Call the API with password=zebracorn\nand log it";
    String task = tasks.create(project, request).id().toString();

    Result text = cli().run("task", "report", task);
    Result json = cli().run("task", "report", task, "-o", "json");

    assertThat(text.out())
        .contains("There is no plan yet", "| Project | " + projectName + " |", "> and log it")
        .doesNotContain("zebracorn", "## Operations", "## Review");
    assertThat(json.out()).contains("password=[REDACTED]").doesNotContain("zebracorn");
    assertThat(JSON.readTree(json.out()).get("plan").isNull()).isTrue();
  }

  @Test
  void listShowsTheNewestTasksFirstOnePageAtATime() throws Exception {
    tasks.create(project, "first");
    tasks.create(project, "second");
    UUID third = tasks.create(project, "third\nwith a second line").id();

    Result page = cli().run("task", "list", "--project", projectName, "--limit", "2");

    assertThat(page.exitCode()).isZero();
    assertThat(page.out())
        .contains("ID", "STATE", shortId(third), "third…", "second", projectName)
        .doesNotContain("first");
    Matcher cursor = Pattern.compile("--cursor (\\S+)").matcher(page.out());
    assertThat(cursor.find()).isTrue();

    Result next =
        cli()
            .run(
                "task",
                "list",
                "--project",
                projectName,
                "--limit",
                "2",
                "--cursor",
                cursor.group(1));
    assertThat(next.exitCode()).isZero();
    assertThat(next.out()).contains("first").doesNotContain("second", "--cursor");

    JsonNode json =
        JSON.readTree(cli().run("task", "list", "--project", projectName, "-o", "json").out());
    assertThat(json.get("items")).hasSize(3);
    assertThat(json.get("nextCursor").isNull()).isTrue();
    JsonNode newest = json.get("items").get(0);
    assertThat(newest.get("id").asString()).isEqualTo(third.toString());
    assertThat(newest.get("request").asString()).isEqualTo("third\nwith a second line");
    assertThat(newest.get("state").asString()).isEqualTo("CREATED");
    // The contract lists these keys in every state: null, not missing.
    assertThat(newest.has("pendingApproval")).isTrue();
    assertThat(newest.get("pendingApproval").isNull()).isTrue();
    assertThat(newest.get("failure").isNull()).isTrue();
    assertThat(newest.get("progress").get("totalSteps").isNull()).isTrue();

    JsonNode oldestFirst =
        JSON.readTree(
            cli()
                .run("task", "list", "--project", projectName, "--order", "asc", "-o", "json")
                .out());
    assertThat(oldestFirst.get("items").get(0).get("request").asString()).isEqualTo("first");
  }

  @Test
  void listFiltersByStateInAnyCaseAndRefusesBadOptions() {
    UUID created = tasks.create(project, "still new").id();
    UUID analyzing = tasks.create(project, "being analysed").id();
    workflow.advance(analyzing, TaskState.ANALYZING, "analysing");

    assertThat(
            ids(
                cli()
                    .run(
                        "task",
                        "list",
                        "--project",
                        projectName,
                        "--state",
                        "analyzing",
                        "-o",
                        "json")))
        .containsExactly(analyzing.toString());
    assertThat(
            ids(
                cli()
                    .run(
                        "task",
                        "list",
                        "--project",
                        projectName,
                        "--state",
                        "CREATED,analyzing",
                        "--sort",
                        "updated",
                        "-o",
                        "json")))
        .containsExactlyInAnyOrder(created.toString(), analyzing.toString());

    assertThat(cli().run("task", "list", "--state", "nope").exitCode()).isEqualTo(ExitCodes.USAGE);
    Result limit = cli().run("task", "list", "--limit", "0", "-o", "json");
    assertThat(limit.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(code(limit)).isEqualTo("VALIDATION_FAILED");
    assertThat(message(limit)).contains("limit must be between 1 and 100");
    assertThat(cli().run("task", "list", "--cursor", "not-a-cursor").exitCode())
        .isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("task", "list", "--project", "no-such-project").exitCode())
        .isEqualTo(ExitCodes.NOT_FOUND);
  }

  @Test
  void showFindsATaskByItsShortIdAndRefusesWhatIsNotAnId() throws Exception {
    UUID task = tasks.create(project, "Add a health endpoint\nwith a test").id();

    Result text = cli().run("task", "show", shortId(task));
    assertThat(text.exitCode()).isZero();
    assertThat(text.out())
        .contains(task.toString(), projectName, "CREATED", "no plan yet")
        .contains("  Add a health endpoint", "  with a test")
        .contains("Cancel: docgen task cancel " + shortId(task));

    JsonNode json = JSON.readTree(cli().run("task", "show", task.toString(), "-o", "json").out());
    assertThat(json.get("id").asString()).isEqualTo(task.toString());
    assertThat(json.get("projectId").asString()).isEqualTo(project.toString());

    Result unknown = cli().run("task", "show", UUID.randomUUID().toString());
    assertThat(unknown.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(unknown.err()).contains("No such task");
    assertThat(cli().run("task", "show", "zzzz").exitCode()).isEqualTo(ExitCodes.USAGE);
    // Three characters are too few to be a reference, even if they start an id.
    assertThat(cli().run("task", "show", task.toString().substring(0, 3)).exitCode())
        .isEqualTo(ExitCodes.USAGE);
    // A LIKE wildcard is not hex: refused before any query.
    assertThat(cli().run("task", "show", "%%%%").exitCode()).isEqualTo(ExitCodes.USAGE);
  }

  @Test
  void historyListsEveryStateChangeOldestFirst() throws Exception {
    UUID task = tasks.create(project, "trace me").id();
    workflow.advance(task, TaskState.ANALYZING, "reading the code");
    workflow.advance(task, TaskState.PLANNING, "writing the plan");

    JsonNode history =
        JSON.readTree(cli().run("task", "history", shortId(task), "-o", "json").out());

    assertThat(history).hasSize(3);
    assertThat(history.get(0).get("from").isNull()).isTrue();
    assertThat(history.get(0).get("to").asString()).isEqualTo("CREATED");
    assertThat(history.get(2).get("from").asString()).isEqualTo("ANALYZING");
    assertThat(history.get(2).get("to").asString()).isEqualTo("PLANNING");
    assertThat(history.get(2).get("reason").asString()).isEqualTo("writing the plan");
    assertThat(cli().run("task", "history", shortId(task)).out())
        .contains("FROM", "TO", "CREATED", "ANALYZING", "writing the plan");
  }

  @Test
  void cancelAsksFirstUnlessConfirmedInAdvanceAndIsFinal() throws Exception {
    UUID task = tasks.create(project, "cancel me").id();
    String id = shortId(task);

    Result script = cli().run("task", "cancel", id);
    assertThat(script.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    Result no = cli().terminal(false).run("task", "cancel", id);
    assertThat(no.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    assertThat(no.err()).contains("Not confirmed: nothing changed");
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.CREATED);

    Result yes = cli().run("task", "cancel", id, "--yes", "-o", "json");
    assertThat(yes.exitCode()).isZero();
    assertThat(JSON.readTree(yes.out()).get("state").asString()).isEqualTo("CANCELLED");

    Result again = cli().terminal(true).run("task", "cancel", id, "-o", "json");
    assertThat(again.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(code(again)).isEqualTo("INVALID_STATE");
    assertThat(message(again)).contains("already CANCELLED");
  }

  @Test
  void cancelAtATerminalAsksAboutThatTask() throws Exception {
    UUID task = tasks.create(project, "cancel me too").id();
    List<String> questions = new ArrayList<>();

    Result result =
        cli()
            .terminal(question -> {
              questions.add(question);
              return true;
            })
            .run("task", "cancel", shortId(task));

    assertThat(result.exitCode()).isZero();
    assertThat(questions).singleElement().asString().contains(shortId(task), "CREATED");
    assertThat(result.out()).contains("Cancelled task " + shortId(task));
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.CANCELLED);
  }

  @Test
  void resumeContinuesAnInterruptedTaskOnlyOnce() throws Exception {
    UUID task = tasks.create(project, "interrupted").id();
    workflow.advance(task, TaskState.ANALYZING, "analysing");
    workflow.fail(task, "INTERRUPTED", "DocGen stopped", true, Actor.SYSTEM);

    assertThat(cli().run("task", "show", shortId(task)).out())
        .contains("FAILED (INTERRUPTED)", "Recoverable", "Next: docgen task resume");

    // No checkpoint yet: the task starts over from CREATED, and the command waits for its plan.
    AgentsByHand agents = new AgentsByHand(core);
    var work =
        agents.when(
            project, TaskState.CREATED, again -> agents.plan(again, AgentsByHand.oneStep("Go on")));
    Result resumed = cli().run("task", "resume", shortId(task));
    work.join();
    assertThat(resumed.exitCode()).isZero();
    assertThat(resumed.out()).contains("now CREATED");

    Result again = cli().run("task", "resume", shortId(task), "-o", "json");
    assertThat(again.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(code(again)).isEqualTo("INVALID_STATE");
  }

  @Test
  void resumeListsTheFilesThatChangedAndLeavesTheTaskAsItWas() throws Exception {
    UUID task = executing("src/App.java");
    Files.createDirectories(repository.resolve("src"));
    Files.writeString(repository.resolve("src/App.java"), "class App {}\n");
    workflow.checkpoint(
        task,
        new CheckpointDraft(
            "operation-1",
            0,
            null,
            Map.of("src/App.java", AuthorizedWriter.sha256("class App {}\n"))));
    workflow.fail(task, "INTERRUPTED", "DocGen stopped", true, Actor.SYSTEM);
    Files.writeString(repository.resolve("src/App.java"), "class App { /* edited by hand */ }\n");

    Result conflict = cli().run("task", "resume", shortId(task), "-o", "json");

    assertThat(conflict.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(code(conflict)).isEqualTo("RESUME_CONFLICT");
    assertThat(message(conflict)).contains("src/App.java");
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.FAILED);

    Files.writeString(repository.resolve("src/App.java"), "class App {}\n");
    var work =
        new AgentsByHand(core)
            .when(
                project,
                TaskState.EXECUTING,
                again -> {
                  workflow.advance(again, TaskState.VALIDATING, "every step is done");
                  workflow.advance(again, TaskState.REVIEWING, "no verification ran");
                  workflow.advance(again, TaskState.COMPLETED, "no automatic review");
                });
    Result resumed = cli().run("task", "resume", shortId(task));
    work.join();
    assertThat(resumed.exitCode()).as(resumed.err()).isZero();
    assertThat(resumed.out()).contains("now EXECUTING", "0 of 1 step");
  }

  @Test
  void taskAloneShowsItsUsage() {
    Result result = cli().run("task");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains("list", "show", "history", "cancel", "resume");
  }

  /** A task in EXECUTING after an approved one-step plan that touches {@code file}. */
  private UUID executing(String file) {
    UUID task = tasks.create(project, "change " + file).id();
    workflow.advance(task, TaskState.ANALYZING, "analysing");
    workflow.advance(task, TaskState.PLANNING, "planning");
    workflow.submitPlan(
        task,
        new PlanDraft(
            "Change one file",
            List.of(new PlanDraft.Step("Edit", "Edit the file", List.of(file))),
            null,
            null));
    tasks.approve(task, ApprovalKind.PLAN, 1);
    tasks.startExecution(task);
    return task;
  }

  private static List<String> ids(Result result) {
    assertThat(result.exitCode()).as(result.err()).isZero();
    return JSON.readTree(result.out())
        .get("items")
        .valueStream()
        .map(item -> item.get("id").asString())
        .toList();
  }

  /** The error code of a command run with {@code -o json}. */
  static String code(Result result) {
    return JSON.readTree(result.err()).at("/error/code").asString();
  }

  static String message(Result result) {
    return JSON.readTree(result.err()).at("/error/message").asString();
  }

  /** The short id the CLI prints in tables and hints. */
  static String shortId(UUID id) {
    return id.toString().substring(0, 8);
  }
}
