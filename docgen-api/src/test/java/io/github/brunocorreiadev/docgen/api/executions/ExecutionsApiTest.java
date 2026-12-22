package io.github.brunocorreiadev.docgen.api.executions;

import static io.github.brunocorreiadev.docgen.api.TestServer.ok;
import static io.github.brunocorreiadev.docgen.api.TestServer.problem;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp;
import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.api.SseClient;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.api.security.ApiCredentials;
import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangePreparer;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeSetRunner;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An execution as a browser session sees it: the diffs, the decisions and the live events, and the
 * one thing a session may not do. The agents stay off and the test plays their part.
 */
class ExecutionsApiTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path temp;

  private TestServer server;
  private ExecutionWorkflow agents;
  private ProjectInfo project;
  private String session;
  private UUID task;

  @BeforeEach
  void start() throws IOException {
    server = TestServer.start(temp.resolve("data"));
    agents = server.bean(ExecutionWorkflow.class);
    ApiCredentials credentials = server.bean(ApiCredentials.class);
    session = credentials.redeemLaunchCode(credentials.issueLaunchCode()).orElseThrow();

    Path repository = Files.createDirectories(temp.resolve("repo"));
    Files.writeString(repository.resolve("a.txt"), "one\ntwo\n");
    ProjectService projects = server.bean(ProjectService.class);
    project = projects.create("shop", repository.toString());
    task = server.bean(TaskService.class).create(project.id(), "Change a.txt").id();
    TaskWorkflow workflow = server.bean(TaskWorkflow.class);
    workflow.advance(task, TaskState.ANALYZING, "analysing");
    workflow.advance(task, TaskState.PLANNING, "planning");
    workflow.submitPlan(
        task,
        new PlanDraft(
            "Change a.txt",
            List.of(new PlanDraft.Step("Change it", "Say it louder", List.of("a.txt"))),
            List.of(),
            List.of()));
    server.bean(TaskService.class).approve(task, ApprovalKind.PLAN, 1);
  }

  @AfterEach
  void stop() {
    server.close();
  }

  @Test
  void aSessionStartsReadsAndDecidesWhileTheEventsNameTheExecution() throws Exception {
    problem(send("POST", "/tasks/" + task + "/execute", null), 409, "WRITE_NOT_ALLOWED");
    assertThat(ok(send("GET", "/tasks/" + task, null), 200).get("state").asString())
        .as("nothing started")
        .isEqualTo("APPROVED");
    allowWrites();

    try (SseClient events =
        SseClient.open(
            server.port(),
            "/api/v1/events?taskId=" + task,
            Map.of("Cookie", ApiCredentials.SESSION_COOKIE + "=" + session))) {
      Response started = send("POST", "/tasks/" + task + "/execute", null);
      String execution = ok(started, 201).get("id").asString();
      assertThat(started.header("Location")).hasValue("/api/v1/executions/" + execution);

      proposeChange();
      JsonNode pending = ok(send("GET", "/tasks/" + task, null), 200).get("pendingApproval");
      assertThat(pending.get("kind").asString()).isEqualTo("OPERATION");
      JsonNode operation =
          ok(send("GET", "/tasks/" + task + "/operations/" + pending.get("version"), null), 200);
      assertThat(operation.get("diffs").get(0).get("diff").asString())
          .isEqualTo("@@ -1,2 +1,2 @@\n one\n-two\n+TWO\n");
      assertThat(operation.get("files").get(0).get("added").asInt()).isOne();
      String decision = "{\"kind\":\"OPERATION\",\"version\":";
      problem(
          send("POST", "/tasks/" + task + "/approve", decision + "7}"), 409, "APPROVAL_OUTDATED");
      ok(send("POST", "/tasks/" + task + "/approve", decision + "1}"), 200);
      server.bean(ChangeSetRunner.class).run(project, task, 1);
      agents.finishStep(task, 1);

      List<JsonNode> seen =
          events.drain(Duration.ofMillis(700)).stream()
              .map(message -> JSON.readTree(message.data()))
              .toList();
      assertThat(seen)
          .extracting(event -> event.get("type").asString())
          .contains("task.step_started", "task.step_completed", "task.progress", "execution.log");
      assertThat(seen)
          .filteredOn(event -> event.get("type").asString().matches("task\\.(step|prog).*|exec.*"))
          .allSatisfy(
              event -> assertThat(event.get("executionId").asString()).isEqualTo(execution));

      JsonNode log = ok(send("GET", "/executions/" + execution + "/log?limit=1", null), 200);
      assertThat(log).hasSize(1);
      assertThat(ok(send("GET", "/executions/" + execution + "/log?after=1", null), 200))
          .isNotEmpty()
          .allSatisfy(line -> assertThat(line.get("sequence").asInt()).isGreaterThan(1));
    }
  }

  /** T-51: whoever steals a session cannot choose what runs, nor learn what is there. */
  @Test
  void aSessionReadsTheCommandsButCannotChangeThem() throws IOException {
    CommandService commands = server.bean(CommandService.class);
    commands.declare(project.id(), new CommandDraft("test", List.of("make"), 60, true, false));
    String path = "/projects/" + project.id() + "/commands";
    String evil = "{\"line\":[\"evil\"],\"preapproved\":true}";

    problem(send("PUT", path + "/evil", evil), 403, "TOKEN_REQUIRED");
    problem(send("PUT", path + "/test", evil), 403, "TOKEN_REQUIRED");
    problem(send("PATCH", path, "{\"enabled\":true}"), 403, "TOKEN_REQUIRED");
    problem(send("DELETE", path + "/test", null), 403, "TOKEN_REQUIRED");
    problem(
        send("DELETE", "/projects/" + UUID.randomUUID() + "/commands/x", null),
        403,
        "TOKEN_REQUIRED");

    JsonNode policy = ok(send("GET", path, null), 200);
    assertThat(policy.get("enabled").asBoolean()).isFalse();
    assertThat(policy.get("commands")).hasSize(1);
    assertThat(policy.get("commands").get(0).get("line").get(0).asString()).isEqualTo("make");

    ok(server.call("PATCH", "/api/v1" + path).json("{\"enabled\":true}").send(), 200);
    assertThat(commands.policy(project.id()).enabled()).isTrue();
    String secret = "{\"line\":[\"curl\",\"password=aaaa-bbbb-cccc\"]}";
    JsonNode refused =
        problem(
            server.call("PUT", "/api/v1" + path + "/leak").json(secret).send(),
            400,
            "VALIDATION_FAILED");
    assertThat(refused.get("detail").asString())
        .contains("looks like a secret")
        .doesNotContain("aaaa-bbbb-cccc");
  }

  /**
   * T-51: the GUI's development proxy adds the server token to what the page sends. The page still
   * has no more power over the commands than a session has.
   */
  @Test
  void theTokenIsNotEnoughForAPageBehindTheDevelopmentProxy() throws IOException {
    CommandService commands = server.bean(CommandService.class);
    commands.declare(project.id(), new CommandDraft("test", List.of("make"), 60, true, false));
    String path = "/api/v1/projects/" + project.id() + "/commands";
    String evil = "{\"line\":[\"evil\"],\"preapproved\":true}";
    String origin = "http://127.0.0.1:" + server.port();
    // What a browser adds by itself; a page can neither set nor remove any of them.
    List<Map.Entry<String, String>> marks =
        List.of(
            Map.entry("Origin", origin),
            Map.entry("Sec-Fetch-Site", "same-origin"),
            Map.entry("Sec-Fetch-Mode", "cors"),
            Map.entry("Sec-Fetch-Dest", "empty"));

    for (Map.Entry<String, String> mark : marks) {
      problem(proxied("PUT", path + "/evil", mark).json(evil).send(), 403, "TOKEN_REQUIRED");
      problem(proxied("PUT", path + "/test", mark).json(evil).send(), 403, "TOKEN_REQUIRED");
      problem(
          proxied("PATCH", path, mark).json("{\"enabled\":true}").send(), 403, "TOKEN_REQUIRED");
      problem(proxied("DELETE", path + "/test", mark).send(), 403, "TOKEN_REQUIRED");
      ok(proxied("GET", path, mark).send(), 200);
    }
    assertThat(commands.policy(project.id()).enabled()).isFalse();
    assertThat(commands.policy(project.id()).commands())
        .singleElement()
        .satisfies(command -> assertThat(command.line()).containsExactly("make"));

    // The rest of the API goes on working through the proxy, as the frontend relies on.
    allowWrites();
    ok(
        proxied("POST", "/api/v1/tasks/" + task + "/execute", Map.entry("Origin", origin)).send(),
        201);
  }

  private RawHttp proxied(String method, String path, Map.Entry<String, String> mark) {
    return server.call(method, path).header(mark.getKey(), mark.getValue());
  }

  private void allowWrites() {
    ProjectService projects = server.bean(ProjectService.class);
    projects.setRepositoryWriteAllowed(project.id(), true);
    project = projects.open(project.id()).project();
  }

  private void proposeChange() {
    agents.startStep(task, 1);
    ChangeDraft.File louder =
        new ChangeDraft.File(
            ChangeAction.MODIFY, "a.txt", null, List.of(new ChangeDraft.Edit("two", "TWO")));
    agents.propose(
        task,
        1,
        server
            .bean(ChangePreparer.class)
            .prepare(project, List.of("a.txt"), new ChangeDraft("Louder", List.of(louder))));
    agents.ask(task, 1);
  }

  /** A request as the GUI sends it: with the cookie, never the token. */
  private Response send(String method, String path, String body) throws IOException {
    RawHttp request =
        RawHttp.to(server.port())
            .header("Cookie", ApiCredentials.SESSION_COOKIE + "=" + session)
            .header("Origin", "http://127.0.0.1:" + server.port())
            .request(method, "/api/v1" + path);
    return body == null ? request.send() : request.json(body).send();
  }
}
