package io.github.brunocorreiadev.docgen.cli;

import static io.github.brunocorreiadev.docgen.cli.TaskCommandTest.code;
import static io.github.brunocorreiadev.docgen.cli.TaskCommandTest.message;
import static io.github.brunocorreiadev.docgen.cli.TaskCommandTest.shortId;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.agents.AgentActivityLog;
import io.github.brunocorreiadev.docgen.backend.agents.AgentDefinition;
import io.github.brunocorreiadev.docgen.backend.agents.AgentRegistry;
import io.github.brunocorreiadev.docgen.backend.agents.ToolOutcome;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen plan "<request>"}, {@code plan reject} and {@code task resume}: the commands that
 * put the agents to work and wait for them. The agents are played by the test; {@code
 * AgentWorkTest} runs the real ones.
 */
@Timeout(120) // A task nobody works on is followed for ever.
class PlanRequestTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String REQUEST = "Add a health endpoint";

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static AgentsByHand agents;
  private static AgentActivityLog activity;
  private static AgentDefinition planner;
  private static int projects;

  @TempDir Path workspace;
  private Path repository;
  private UUID project;

  @BeforeAll
  static void openCore() {
    core = InProcessCore.open(dataDirectory);
    tasks = core.service(TaskService.class);
    workflow = core.service(TaskWorkflow.class);
    agents = new AgentsByHand(core);
    activity = core.service(AgentActivityLog.class);
    planner =
        core.service(AgentRegistry.class).agents().stream()
            .filter(agent -> agent.id().equals("planner"))
            .findFirst()
            .orElseThrow();
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  @BeforeEach
  void newProject() throws Exception {
    repository = Files.createDirectories(workspace.resolve("shop-" + projects++));
    project = AgentsByHand.project(core, repository);
  }

  /** A CLI started inside the project's directory, so no command names the project. */
  private CliRunner cli() {
    return new CliRunner(repository).sharedCore(core).env("NO_COLOR", "1");
  }

  @Test
  void aRequestBecomesATaskAndTheCommandWaitsForItsPlan() {
    CompletableFuture<UUID> work =
        agents.when(
            project,
            TaskState.CREATED,
            task -> {
              activity.started(task, planner, "Planning");
              activity.tool(task, planner, "read_file", ToolOutcome.SUCCEEDED, "README.md");
              activity.tool(task, planner, "run_command", ToolOutcome.REFUSED, "not allowed");
              agents.plan(task, AgentsByHand.oneStep("Expose the health"));
            });

    Result result = cli().run("plan", REQUEST, "--model", "qwen3:8b");

    String id = shortId(work.join());
    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(result.err())
        .containsSubsequence(
            "Task " + id + " on ",
            "with qwen3:8b",
            "Planning...",
            "  read_file: README.md",
            "  run_command: not allowed (refused)");
    assertThat(result.out())
        .contains("Plan v1 for task " + id, "Expose the health", "1. Add the endpoint")
        .contains("Approve: docgen plan approve " + id + " --version 1");
    assertThat(cli().run("task", "show", id).out()).contains("qwen3:8b", REQUEST);
  }

  @Test
  void jsonOutputIsTheTaskAndNothingElse() throws Exception {
    CompletableFuture<UUID> work =
        agents.when(
            project,
            TaskState.CREATED,
            task -> agents.plan(task, AgentsByHand.oneStep("Expose the health")));

    Result result = cli().run("plan", REQUEST, "--model", "m", "-o", "json");

    JsonNode task = JSON.readTree(result.out());
    assertThat(task.get("id").asString()).isEqualTo(work.join().toString());
    assertThat(task.get("state").asString()).isEqualTo("WAITING_APPROVAL");
    assertThat(task.get("model").asString()).isEqualTo("m");
    assertThat(result.err()).isEmpty();
  }

  @Test
  void aFailedTaskFailsTheCommandAndSaysHowToGoOn() throws Exception {
    CompletableFuture<UUID> work =
        agents.when(
            project,
            TaskState.CREATED,
            task -> workflow.fail(task, "PROVIDER_UNAVAILABLE", "no answer", true, Actor.SYSTEM));

    Result result = cli().run("plan", REQUEST, "--model", "m", "-o", "json");

    String id = shortId(work.join());
    assertThat(result.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    assertThat(code(result)).isEqualTo("PROVIDER_UNAVAILABLE");
    assertThat(message(result)).isEqualTo("Task " + id + " failed: no answer");
    assertThat(result.err()).contains("Start Ollama", "docgen task resume " + id);
    // The document is there too: the task exists, and a script needs its id to resume it.
    assertThat(JSON.readTree(result.out()).at("/failure/recoverable").asBoolean()).isTrue();
  }

  @Test
  void aTaskCancelledElsewhereEndsTheCommand() {
    CompletableFuture<UUID> work = agents.when(project, TaskState.CREATED, tasks::cancel);

    Result result = cli().run("plan", REQUEST, "--model", "m");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(result.err()).contains("Task " + shortId(work.join()) + " was cancelled");
  }

  @Test
  void aRequestThatCannotStartCreatesNoTask() {
    Result noModel = cli().run("plan", REQUEST, "-o", "json");
    assertThat(noModel.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(code(noModel)).isEqualTo("MODEL_NOT_CHOSEN");
    assertThat(noModel.err()).contains("--model <name>");

    Result typo = cli().run("plan", "aprove", "--model", "m");
    assertThat(typo.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(typo.err()).contains("'aprove' is not a command");
    assertThat(cli().run("plan", "  ", "--model", "m").exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("plan", "a b".repeat(3000), "--model", "m").err())
        .contains("longer than 8000 characters");
    // Without the quotes the second word is not part of the request.
    assertThat(cli().run("plan", "Add", "a", "test", "--model", "m").exitCode())
        .isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("plan", REQUEST, "--model", "a b").exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("plan", REQUEST, "--model", " ").exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("plan", REQUEST, "--model", "m", "--project", "nothing").exitCode())
        .isEqualTo(ExitCodes.NOT_FOUND);

    assertThat(tasks.list(TaskQuery.firstPage().withProject(project)).items()).isEmpty();
  }

  @Test
  void theModelOfTheSettingsIsUsedWhenNoneIsNamed() throws Exception {
    SettingsService settings = core.service(SettingsService.class);
    settings.set(Settings.AI_MODEL, "llama3.2");
    try {
      CompletableFuture<UUID> work =
          agents.when(
              project,
              TaskState.CREATED,
              task -> agents.plan(task, AgentsByHand.oneStep("Expose the health")));
      Result result = cli().run("plan", REQUEST, "-o", "json");
      work.join();
      assertThat(JSON.readTree(result.out()).get("model").asString()).isEqualTo("llama3.2");
    } finally {
      settings.set(Settings.AI_MODEL, "");
    }
  }

  @Test
  void rejectWaitsForTheNextPlanAndShowsOnlyWhatIsNew() {
    UUID task = tasks.create(project, REQUEST).id();
    activity.started(task, planner, "Planning the first time");
    agents.plan(task, AgentsByHand.oneStep("First try"));
    CompletableFuture<UUID> work =
        agents.when(
            project,
            TaskState.PLANNING,
            again -> {
              activity.started(again, planner, "Planning again");
              agents.plan(again, AgentsByHand.oneStep("Second try"));
            });

    Result result = cli().run("plan", "reject", shortId(task), "--comment", "Split the step");

    work.join();
    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(result.out())
        .containsSubsequence("Rejected version 1", "PLANNING", "Plan v2", "Second try");
    assertThat(result.err()).contains("Planning again...").doesNotContain("the first time");
    assertThat(tasks.rejection(task)).isEmpty();
  }

  @Test
  void resumeWaitsForThePlanToo() {
    UUID task = tasks.create(project, REQUEST).id();
    workflow.fail(task, TaskWorkflow.INTERRUPTED, "DocGen stopped", true, Actor.SYSTEM);
    CompletableFuture<UUID> work =
        agents.when(
            project,
            TaskState.CREATED,
            again -> agents.plan(again, AgentsByHand.oneStep("Expose the health")));

    Result result = cli().run("task", "resume", shortId(task));

    work.join();
    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(result.out()).containsSubsequence("now CREATED, no plan yet", "Plan v1");
  }

  @Test
  void agentsAreListedWithWhatTheyMayDo() throws Exception {
    Result list = cli().run("agent", "list");
    assertThat(list.exitCode()).isZero();
    assertThat(list.out())
        .contains("orchestrator", "COORDINATE_TASKS")
        .contains("planner", "PROPOSE_PLAN, READ_FILES, SEARCH_CODE, SEARCH_MEMORY")
        .contains("executor", "PROPOSE_CHANGES", "RUN_COMMANDS");
    assertThat(cli().run("agent", "status").out()).containsSubsequence("planner", "IDLE");
    JsonNode json = JSON.readTree(cli().run("agent", "status", "-o", "json").out());
    assertThat(json.get(0).get("status").asString()).isEqualTo("IDLE");
    assertThat(json.get(0).get("currentTaskId").isNull()).isTrue();
    assertThat(cli().run("agent").exitCode()).isEqualTo(ExitCodes.USAGE);
  }
}
