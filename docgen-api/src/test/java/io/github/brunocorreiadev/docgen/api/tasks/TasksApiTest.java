package io.github.brunocorreiadev.docgen.api.tasks;

import static io.github.brunocorreiadev.docgen.api.TestServer.invalidField;
import static io.github.brunocorreiadev.docgen.api.TestServer.ok;
import static io.github.brunocorreiadev.docgen.api.TestServer.problem;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.CheckpointDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/**
 * The {@code Tasks} resources against a real server. Most tests keep the agents off and drive the
 * Core's {@link TaskWorkflow} directly, the way the agents do, to check what the API shows and
 * accepts at each state. Each test starts a server of its own: the tests stay independent of their
 * order, and none spends another's share of the rate limit (a burst of 40 requests per client).
 */
class TasksApiTest {

  @TempDir Path temp;

  private TestServer server;
  private TaskService tasks;
  private TaskWorkflow workflow;
  private int repositories;

  @BeforeEach
  void start() throws IOException {
    server = TestServer.start(temp.resolve("data"));
    tasks = server.bean(TaskService.class);
    workflow = server.bean(TaskWorkflow.class);
  }

  @AfterEach
  void stop() {
    server.close();
  }

  @Test
  void listsOnePageAtATimeWithTheContractsFilters() throws IOException {
    UUID project = newProject();
    UUID other = newProject();
    UUID first = tasks.create(project, "first").id();
    UUID second = tasks.create(project, "second").id();
    UUID third = tasks.create(project, "third").id();
    tasks.create(other, "elsewhere");
    tasks.cancel(first);
    String mine = "/api/v1/tasks?projectId=" + project;

    // Newest first by default, in pages that follow the cursor.
    JsonNode page = ok(get(mine + "&limit=2"), 200);
    assertThat(ids(page)).containsExactly(third.toString(), second.toString());
    String cursor = page.get("nextCursor").asString();
    JsonNode last = ok(get(mine + "&limit=2&cursor=" + cursor), 200);
    assertThat(ids(last)).containsExactly(first.toString());
    assertThat(last.get("nextCursor").isNull()).isTrue();

    assertThat(ids(ok(get(mine + "&order=asc"), 200)))
        .containsExactly(first.toString(), second.toString(), third.toString());
    assertThat(ids(ok(get(mine + "&sort=updatedAt"), 200)))
        .as("the cancelled task changed last")
        .startsWith(first.toString());
    assertThat(ids(ok(get(mine + "&state=CANCELLED"), 200))).containsExactly(first.toString());
    assertThat(ids(ok(get(mine + "&state=CREATED&state=FAILED"), 200)))
        .containsExactly(third.toString(), second.toString());
    // The short id the CLI prints, in any case, as the CLI's client mode will send it (B4-8).
    String start = second.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    assertThat(ids(ok(get(mine + "&idPrefix=" + start), 200))).containsExactly(second.toString());
    assertThat(ids(ok(get("/api/v1/tasks?projectId=" + UUID.randomUUID()), 200))).isEmpty();
  }

  @Test
  void badListParametersNameTheField() throws IOException {
    UUID project = newProject();
    tasks.create(project, "first");
    tasks.create(project, "second");
    String cursor = ok(get("/api/v1/tasks?limit=1"), 200).get("nextCursor").asString();

    assertThat(invalidField(get("/api/v1/tasks?limit=0"))).isEqualTo("limit");
    assertThat(invalidField(get("/api/v1/tasks?limit=101"))).isEqualTo("limit");
    assertThat(invalidField(get("/api/v1/tasks?limit=ten"))).isEqualTo("limit");
    assertThat(invalidField(get("/api/v1/tasks?sort=name"))).isEqualTo("sort");
    assertThat(invalidField(get("/api/v1/tasks?order=newest"))).isEqualTo("order");
    assertThat(invalidField(get("/api/v1/tasks?state=DONE"))).isEqualTo("state");
    assertThat(invalidField(get("/api/v1/tasks?state=created"))).isEqualTo("state");
    assertThat(invalidField(get("/api/v1/tasks?projectId=not-a-uuid"))).isEqualTo("projectId");
    assertThat(invalidField(get("/api/v1/tasks?idPrefix=xyz"))).isEqualTo("idPrefix");
    assertThat(invalidField(get("/api/v1/tasks?idPrefix=%25"))).isEqualTo("idPrefix");
    assertThat(invalidField(get("/api/v1/tasks?idPrefix="))).isEqualTo("idPrefix");
    assertThat(invalidField(get("/api/v1/tasks?idPrefix=" + "a".repeat(37)))).isEqualTo("idPrefix");
    assertThat(invalidField(get("/api/v1/tasks?cursor=" + "a".repeat(1025)))).isEqualTo("cursor");
    // A cursor is valid only for the order it was made for; the Core refuses it without a field.
    JsonNode wrongOrder =
        problem(get("/api/v1/tasks?order=asc&cursor=" + cursor), 400, "VALIDATION_FAILED");
    assertThat(wrongOrder.get("detail").asString()).contains("cursor");
    problem(get("/api/v1/tasks?cursor=" + "a".repeat(300)), 400, "VALIDATION_FAILED");
  }

  @Test
  void showsATaskWithItsPendingApprovalHistoryAndPlan() throws IOException {
    UUID task = waitingForPlan(newProject());

    JsonNode body = ok(get("/api/v1/tasks/" + task), 200);
    assertThat(body.get("id").asString()).isEqualTo(task.toString());
    assertThat(body.get("request").asString()).isEqualTo("Expose the health of the service");
    assertThat(body.get("state").asString()).isEqualTo("WAITING_APPROVAL");
    assertThat(body.get("pendingApproval").get("kind").asString()).isEqualTo("PLAN");
    assertThat(body.get("pendingApproval").get("version").asInt()).isOne();
    Instant.parse(body.get("pendingApproval").get("requestedAt").asString());
    assertThat(body.get("progress").get("completedSteps").asInt()).isZero();
    assertThat(body.get("progress").get("totalSteps").asInt()).isEqualTo(2);
    // Absent values are written as null, so a client reads the same keys in every state.
    assertThat(body.get("failure").isNull()).isTrue();
    assertThat(body.get("progress").get("currentStep").isNull()).isTrue();

    JsonNode history = ok(get("/api/v1/tasks/" + task + "/transitions"), 200);
    assertThat(history.findValuesAsString("to"))
        .containsExactly("CREATED", "ANALYZING", "PLANNING", "WAITING_APPROVAL");
    assertThat(history.get(0).get("from").isNull()).isTrue();
    assertThat(history.get(0).get("actor").asString()).isEqualTo("USER");
    assertThat(history.get(1).get("actor").asString()).isEqualTo("AGENT");

    JsonNode plan = ok(get("/api/v1/tasks/" + task + "/plan"), 200);
    assertThat(plan.get("taskId").asString()).isEqualTo(task.toString());
    assertThat(plan.get("version").asInt()).isOne();
    assertThat(plan.get("steps")).hasSize(2);
    assertThat(plan.get("steps").get(0).get("index").asInt()).isOne();
    assertThat(plan.get("steps").get(0).get("files").get(0).asString())
        .isEqualTo("src/Health.java");
    assertThat(plan.get("risks").get(0).asString()).isEqualTo("Clients may cache the answer");
    assertThat(plan.get("acceptanceCriteria").get(0).asString())
        .isEqualTo("GET /health answers 200");
  }

  @Test
  void anUnknownOrMalformedTaskAndAMissingPlanAreReported() throws IOException {
    UUID fresh = tasks.create(newProject(), "no plan yet").id();

    problem(get("/api/v1/tasks/" + UUID.randomUUID()), 404, "NOT_FOUND");
    problem(get("/api/v1/tasks/" + UUID.randomUUID() + "/transitions"), 404, "NOT_FOUND");
    problem(post("/api/v1/tasks/" + UUID.randomUUID() + "/cancel", null), 404, "NOT_FOUND");
    JsonNode noPlan = problem(get("/api/v1/tasks/" + fresh + "/plan"), 404, "NOT_FOUND");
    assertThat(noPlan.get("detail").asString()).contains("no plan");
    assertThat(invalidField(get("/api/v1/tasks/not-a-task"))).isEqualTo("taskId");
  }

  @Test
  void anApprovalMustNameTheVersionTheUserRead() throws IOException {
    UUID task = waitingForPlan(newProject());
    String approve = "/api/v1/tasks/" + task + "/approve";

    JsonNode outdated =
        problem(post(approve, "{\"kind\":\"PLAN\",\"version\":2}"), 409, "APPROVAL_OUTDATED");
    assertThat(outdated.get("detail").asString()).contains("version");
    problem(post(approve, "{\"kind\":\"OPERATION\",\"version\":1}"), 409, "APPROVAL_OUTDATED");
    assertThat(ok(get("/api/v1/tasks/" + task), 200).get("state").asString())
        .isEqualTo("WAITING_APPROVAL");

    JsonNode approved = ok(post(approve, "{\"kind\":\"PLAN\",\"version\":1}"), 200);
    assertThat(approved.get("state").asString()).isEqualTo("APPROVED");
    assertThat(approved.get("pendingApproval").isNull()).isTrue();
    problem(post(approve, "{\"kind\":\"PLAN\",\"version\":1}"), 409, "INVALID_STATE");
  }

  @Test
  void decisionBodiesAreCheckedFieldByField() throws IOException {
    UUID task = waitingForPlan(newProject());
    String approve = "/api/v1/tasks/" + task + "/approve";
    String reject = "/api/v1/tasks/" + task + "/reject";

    assertThat(invalidField(post(approve, "{\"version\":1}"))).isEqualTo("kind");
    assertThat(invalidField(post(approve, "{\"kind\":\"plan\",\"version\":1}"))).isEqualTo("kind");
    assertThat(invalidField(post(approve, "{\"kind\":\"PLAN\"}"))).isEqualTo("version");
    assertThat(invalidField(post(approve, "{\"kind\":\"PLAN\",\"version\":0}")))
        .isEqualTo("version");
    // A fraction is not truncated into another version, and unknown fields are refused.
    problem(post(approve, "{\"kind\":\"PLAN\",\"version\":1.5}"), 400, "VALIDATION_FAILED");
    problem(post(approve, "{\"kind\":\"PLAN\",\"version\":1,\"x\":1}"), 400, "VALIDATION_FAILED");
    problem(post(approve, null), 400, "VALIDATION_FAILED");

    assertThat(invalidField(post(reject, "{\"kind\":\"PLAN\",\"version\":1}")))
        .isEqualTo("comment");
    assertThat(invalidField(post(reject, "{\"kind\":\"PLAN\",\"version\":1,\"comment\":\"\"}")))
        .isEqualTo("comment");
    String tooLong = "x".repeat(4001);
    assertThat(
            invalidField(
                post(reject, "{\"kind\":\"PLAN\",\"version\":1,\"comment\":\"" + tooLong + "\"}")))
        .isEqualTo("comment");
    // Within the length but refused by the Core (a control character).
    problem(
        post(reject, "{\"kind\":\"PLAN\",\"version\":1,\"comment\":\"bad\\u0007bell\"}"),
        400,
        "VALIDATION_FAILED");

    assertThat(tasks.get(task).state()).isEqualTo(TaskState.WAITING_APPROVAL);
  }

  @Test
  void aRejectedPlanGoesBackToPlanningWithTheComment() throws IOException {
    UUID task = waitingForPlan(newProject());

    JsonNode rejected =
        ok(
            post(
                "/api/v1/tasks/" + task + "/reject",
                "{\"kind\":\"PLAN\",\"version\":1,\"comment\":\"Keep the old endpoint too\"}"),
            200);

    assertThat(rejected.get("state").asString()).isEqualTo("PLANNING");
    assertThat(rejected.get("pendingApproval").isNull()).isTrue();
    JsonNode history = ok(get("/api/v1/tasks/" + task + "/transitions"), 200);
    JsonNode lastMove = history.get(history.size() - 1);
    assertThat(lastMove.get("to").asString()).isEqualTo("PLANNING");
    assertThat(lastMove.get("reason").asString()).isEqualTo("Keep the old endpoint too");
  }

  @Test
  void cancellingAnswers202AndAFinalTaskStaysFinal() throws IOException {
    UUID task = waitingForPlan(newProject());

    JsonNode cancelled = ok(post("/api/v1/tasks/" + task + "/cancel", null), 202);

    assertThat(cancelled.get("state").asString()).isEqualTo("CANCELLED");
    assertThat(cancelled.get("pendingApproval").isNull()).isTrue();
    problem(post("/api/v1/tasks/" + task + "/cancel", null), 409, "INVALID_STATE");
    problem(post("/api/v1/tasks/" + task + "/resume", null), 409, "INVALID_STATE");
  }

  @Test
  void anInterruptedTaskResumesUnlessItsFilesChanged() throws IOException {
    Path repository = newRepository();
    UUID project = server.bean(ProjectService.class).create(null, repository.toString()).id();
    UUID task = waitingForPlan(project);
    tasks.approve(task, ApprovalKind.PLAN, 1);
    tasks.startExecution(task);
    Files.writeString(repository.resolve("Health.java"), "class Health {}");
    workflow.checkpoint(
        task,
        new CheckpointDraft(
            "step-1", 1, null, Map.of("Health.java", AuthorizedWriter.sha256("class Health {}"))));
    workflow.fail(task, TaskWorkflow.INTERRUPTED, "the server stopped", true, Actor.SYSTEM);

    JsonNode failed = ok(get("/api/v1/tasks/" + task), 200);
    assertThat(failed.get("state").asString()).isEqualTo("FAILED");
    assertThat(failed.get("failure").get("code").asString()).isEqualTo("INTERRUPTED");
    assertThat(failed.get("failure").get("recoverable").asBoolean()).isTrue();

    Files.writeString(repository.resolve("Health.java"), "edited by hand");
    JsonNode conflict =
        problem(post("/api/v1/tasks/" + task + "/resume", null), 409, "RESUME_CONFLICT");
    assertThat(conflict.get("detail").asString()).contains("Health.java");
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.FAILED);

    Files.writeString(repository.resolve("Health.java"), "class Health {}");
    JsonNode resumed = ok(post("/api/v1/tasks/" + task + "/resume", null), 200);
    assertThat(resumed.get("state").asString()).isEqualTo("EXECUTING");
    assertThat(resumed.get("progress").get("completedSteps").asInt()).isOne();
    assertThat(resumed.get("failure").isNull()).isTrue();
  }

  @Test
  void createsATaskWithTheModelNamedOrTheOneChosen() throws IOException {
    UUID project = newProject();
    String request = "{\"projectId\":\"" + project + "\",\"request\":\"Add a test\"";

    JsonNode refused = problem(post("/api/v1/tasks", request + "}"), 409, "MODEL_NOT_CHOSEN");
    assertThat(refused.get("detail").asString()).contains("model");
    Response response = post("/api/v1/tasks", request + ",\"model\":\"qwen3:8b\"}");
    JsonNode named = ok(response, 201);
    assertThat(named.get("state").asString()).isEqualTo("CREATED");
    assertThat(named.get("model").asString()).isEqualTo("qwen3:8b");
    assertThat(response.header("Location")).hasValue("/api/v1/tasks/" + named.get("id").asString());
    server.bean(SettingsService.class).set(Settings.AI_MODEL, "llama3.2");
    assertThat(ok(post("/api/v1/tasks", request + "}"), 201).get("model").asString())
        .isEqualTo("llama3.2");

    assertThat(invalidField(post("/api/v1/tasks", request + ",\"model\":\"a b\"}")))
        .isEqualTo("model");
    assertThat(invalidField(post("/api/v1/tasks", "{\"projectId\":\"" + project + "\"}")))
        .isEqualTo("request");
    problem(
        post(
            "/api/v1/tasks",
            "{\"projectId\":\"" + project + "\",\"request\":\"a\\u0007b\",\"model\":\"m\"}"),
        400,
        "VALIDATION_FAILED");
    assertThat(ids(ok(get("/api/v1/tasks?projectId=" + project), 200))).hasSize(2);
  }

  @Test
  void theAgentsWorkInTheBackgroundAndTheirActivityStays() throws Exception {
    server.close();
    // No engine is configured: the whole path runs up to the first call to a model.
    server = TestServer.start(temp.resolve("data"), TestServer.AGENTS_ON);
    tasks = server.bean(TaskService.class);
    UUID project = newProject();

    String task =
        ok(
                post(
                    "/api/v1/tasks",
                    "{\"projectId\":\""
                        + project
                        + "\",\"request\":\"Add a test\",\"model\":\"m\"}"),
                201)
            .get("id")
            .asString();
    for (int i = 0; i < 200 && !tasks.get(UUID.fromString(task)).state().isFinal(); i++) {
      Thread.sleep(50);
    }

    JsonNode failed = ok(get("/api/v1/tasks/" + task), 200);
    assertThat(failed.get("state").asString()).isEqualTo("FAILED");
    assertThat(failed.get("failure").get("code").asString()).isEqualTo("ENGINE_UNAVAILABLE");
    assertThat(failed.get("failure").get("recoverable").asBoolean()).isTrue();
    JsonNode activity = ok(get("/api/v1/tasks/" + task + "/activity"), 200);
    assertThat(activity)
        .extracting(line -> line.get("agentId").asString() + " " + line.get("kind").asString())
        .containsExactly(
            "orchestrator STARTED", "orchestrator FINISHED", "planner STARTED", "planner FINISHED");
    assertThat(ok(get("/api/v1/tasks/" + task + "/activity?after=3"), 200))
        .singleElement()
        .satisfies(line -> {
          assertThat(line.get("sequence").asInt()).isEqualTo(4);
          assertThat(line.get("summary").asString()).contains("ENGINE_UNAVAILABLE");
        });
    assertThat(ok(get("/api/v1/agents"), 200))
        .extracting(agent -> agent.get("id").asString() + " " + agent.get("status").asString())
        .containsExactly(
            "orchestrator IDLE",
            "planner IDLE",
            "executor IDLE",
            "reviewer IDLE",
            "debugger IDLE",
            "documenter IDLE",
            "memory IDLE");
  }

  private UUID waitingForPlan(UUID project) {
    UUID task = tasks.create(project, "Expose the health of the service").id();
    workflow.advance(task, TaskState.ANALYZING, "analysing");
    workflow.advance(task, TaskState.PLANNING, "planning");
    workflow.submitPlan(
        task,
        new PlanDraft(
            "Expose the health of the service",
            List.of(
                new PlanDraft.Step(
                    "Add the endpoint", "Return 200 with the version", List.of("src/Health.java")),
                new PlanDraft.Step("Document it", "Describe the endpoint in the README", null)),
            List.of("Clients may cache the answer"),
            List.of("GET /health answers 200")));
    return task;
  }

  private UUID newProject() throws IOException {
    return server.bean(ProjectService.class).create(null, newRepository().toString()).id();
  }

  private Path newRepository() throws IOException {
    return Files.createDirectories(temp.resolve("repos").resolve("r" + repositories++));
  }

  private Response get(String target) throws IOException {
    return server.call("GET", target).send();
  }

  /** A POST with a JSON body, or with none when {@code json} is null. */
  private Response post(String target, String json) throws IOException {
    var request = server.call("POST", target);
    return (json == null ? request : request.json(json)).send();
  }

  private static List<String> ids(JsonNode page) {
    List<String> ids = new ArrayList<>();
    page.get("items").forEach(task -> ids.add(task.get("id").asString()));
    return ids;
  }
}
