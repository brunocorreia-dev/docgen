package io.github.brunocorreiadev.docgen.cli.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import io.github.brunocorreiadev.docgen.api.model.InspectionView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.AbstractThrowableAssert;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The client side of D-30: the gateway that sends the commands' calls to a real {@code docgen
 * serve}. Every answer must equal what {@link LocalGateway} returns from the same Core, and every
 * refusal must carry the contract's code with the exit code the CLI gives it in process.
 *
 * <p>{@link RemoteGatewayProtocolTest} covers what only a misbehaving server shows.
 */
class RemoteGatewayTest {

  static final String TOKEN = "t".repeat(43);

  @TempDir static Path data;
  @TempDir static Path workspace;

  private static ServerCore server;
  private static LocalGateway local;
  private static RemoteGateway remote;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static UUID project;
  private static int repositories;

  @BeforeAll
  static void startServer() throws Exception {
    server = ServerCore.start(data, 0);
    local = new LocalGateway(server);
    remote = new RemoteGateway(server.discovery().orElseThrow(), "test");
    tasks = server.service(TaskService.class);
    workflow = server.service(TaskWorkflow.class);
    project = UUID.fromString(local.addProject("billing", repository().toString()).id());
  }

  @AfterAll
  static void stopServer() {
    remote.close();
    server.close();
  }

  private static Path repository() throws IOException {
    Path repository = Files.createDirectories(workspace.resolve("repo-" + repositories++));
    Files.writeString(repository.resolve("Main.java"), "class Main {}\n");
    return repository;
  }

  private static UUID waitingForPlan(String request) {
    UUID task = tasks.create(project, request).id();
    workflow.advance(task, TaskState.ANALYZING, "analysing");
    workflow.advance(task, TaskState.PLANNING, "planning");
    workflow.submitPlan(
        task,
        new PlanDraft(
            "Expose the state of the service",
            List.of(new PlanDraft.Step("Add the endpoint", "Return 200", List.of("Health.java"))),
            List.of("Clients may cache the answer"),
            List.of("GET /health answers 200")));
    return task;
  }

  @Test
  void readsTheSameDocumentsAsTheCoreInProcess() {
    UUID planned = waitingForPlan("Add a health endpoint");
    UUID created = tasks.create(project, "Not planned yet").id();
    String prefix = planned.toString().substring(0, 8);
    Gateway.TaskFilter waiting =
        new Gateway.TaskFilter(
            project, EnumSet.of(TaskState.WAITING_APPROVAL), true, false, 10, null);

    assertThat(remote.projects()).isEqualTo(local.projects());
    assertThat(remote.project(project)).isEqualTo(local.project(project));
    assertThat(remote.task(created)).isEqualTo(local.task(created));
    assertThat(remote.transitions(planned)).isEqualTo(local.transitions(planned));
    assertThat(remote.plan(planned)).isEqualTo(local.plan(planned));
    assertThat(remote.tasks(waiting)).isEqualTo(local.tasks(waiting));
    assertThat(remote.tasks(waiting).items()).extracting(TaskView::id).contains(planned.toString());
    assertThat(remote.tasksByIdPrefix(prefix, 5)).isEqualTo(local.tasksByIdPrefix(prefix, 5));
  }

  @Test
  void reportsWhatOnlyTheTimeOfTheCheckSetsApart() {
    // Both documents carry the moment they were made; everything else must match.
    InspectionView viaServer = remote.inspect(project);
    InspectionView inProcess = local.inspect(project);
    assertThat(viaServer)
        .usingRecursiveComparison()
        .ignoringFields("inspectedAt")
        .isEqualTo(inProcess);
    assertThat(viaServer.includedFiles()).isEqualTo(1);

    StatusView status = remote.status();
    assertThat(status)
        .usingRecursiveComparison()
        .ignoringFields("checkedAt")
        .isEqualTo(local.status());
  }

  @Test
  void decisionsSentToTheServerChangeTheTaskAsInProcess() {
    UUID approved = waitingForPlan("Approve me");
    UUID rejected = waitingForPlan("Reject me");
    UUID cancelled = tasks.create(project, "Cancel me").id();

    assertThat(remote.approvePlan(approved, 1)).isEqualTo(local.task(approved));
    assertThat(local.task(approved).state()).isEqualTo("APPROVED");

    remote.rejectPlan(rejected, 1, "Split the first step");
    assertThat(local.transitions(rejected).getLast().reason()).isEqualTo("Split the first step");

    // 202 Accepted with the cancelled task in the body.
    assertThat(remote.cancel(cancelled).state()).isEqualTo("CANCELLED");
  }

  /** Both sides refuse with the same code and the same sentence. */
  @Test
  void reviewsAndDebugAreReadAndRefusedAsInProcess() {
    UUID task = waitingForPlan("Nothing to review yet");

    assertThat(remote.reviews(task)).isEqualTo(local.reviews(task)).isEmpty();
    assertRefused(() -> remote.review(task, 1), ExitCodes.NOT_FOUND, "NOT_FOUND")
        .satisfies(
            e -> assertThat(e.getMessage()).contains("The task has no review with this number."));
    assertRefused(() -> remote.debug(task), ExitCodes.CONFLICT, "INVALID_STATE")
        .satisfies(e -> assertThat(e.getMessage()).contains("no verification failed"));
    server.service(SettingsService.class).set(Settings.AI_MODEL, "test-model");
    assertRefused(() -> remote.requestReview(task), ExitCodes.CONFLICT, "INVALID_STATE")
        .satisfies(e ->
            assertThat(e.getMessage())
                .contains("The task is not over: it is reviewed at its end."));
  }

  @Test
  void aProjectAddedThroughTheServerIsTheOneTheCoreStored() throws Exception {
    ProjectView added = remote.addProject(null, repository().toString());

    assertThat(local.project(UUID.fromString(added.id()))).isEqualTo(added);
    assertThat(added.name()).startsWith("repo-");
  }

  @Test
  void refusalsCarryTheContractsCodeAndTheCliExitCode() throws Exception {
    UUID unplanned = tasks.create(project, "No plan").id();
    UUID planned = waitingForPlan("Outdated approval");

    assertRefused(() -> remote.project(UUID.randomUUID()), ExitCodes.NOT_FOUND, "NOT_FOUND")
        .satisfies(e -> assertThat(e.getMessage()).isEqualTo("No such project."))
        .satisfies(e -> assertThat(e.hint()).contains("docgen project list"));
    assertRefused(() -> remote.task(UUID.randomUUID()), ExitCodes.NOT_FOUND, "NOT_FOUND")
        .satisfies(e -> assertThat(e.hint()).contains("docgen task list"));
    assertRefused(() -> remote.plan(unplanned), ExitCodes.NOT_FOUND, "NOT_FOUND")
        .satisfies(e -> assertThat(e.getMessage()).isEqualTo("The task has no plan yet."));
    assertRefused(() -> remote.approvePlan(planned, 2), ExitCodes.CONFLICT, "APPROVAL_OUTDATED");
    assertRefused(() -> remote.resume(unplanned), ExitCodes.CONFLICT, "INVALID_STATE");

    Path registered = Path.of(local.project(project).repositoryPath());
    assertRefused(
        () -> remote.addProject(null, registered.toString()), ExitCodes.CONFLICT, "PROJECT_EXISTS");
    assertRefused(
            () -> remote.addProject(null, workspace.resolve("missing").toString()),
            ExitCodes.USAGE,
            "VALIDATION_FAILED")
        .satisfies(e ->
            assertThat(e.getMessage())
                .isEqualTo("One or more fields are invalid: path must be an existing directory."));
  }

  @Test
  void aWrongTokenIsUnauthenticatedAndNeverShown() {
    ServerDiscovery real = server.discovery().orElseThrow();
    String wrong = "w".repeat(43);
    try (RemoteGateway stale = new RemoteGateway(withToken(real, wrong), "test")) {
      assertRefused(stale::projects, ExitCodes.UNAVAILABLE, "UNAUTHENTICATED")
          .satisfies(e -> assertThat(e.getMessage() + e.hint()).doesNotContain(wrong));
    }
  }

  @Test
  void namesTheServerAndItsContract() {
    ServerDiscovery discovery = server.discovery().orElseThrow();

    assertThat(remote.server()).contains(discovery.baseUrl());
    assertThat(remote.version().apiContract()).isEqualTo(ApiVersion.CONTRACT);
  }

  static AbstractThrowableAssert<?, CliException> assertRefused(
      ThrowingCallable call, int exitCode, String code) {
    CliException[] caught = new CliException[1];
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            CliException.class,
            e -> {
              assertThat(e.code()).isEqualTo(code);
              assertThat(e.exitCode()).isEqualTo(exitCode);
              caught[0] = e;
            });
    return assertThat(caught[0]);
  }

  static ServerDiscovery discovery(int port) {
    return new ServerDiscovery(
        ServerDiscovery.FORMAT,
        ProcessHandle.current().pid(),
        "127.0.0.1",
        port,
        TOKEN,
        "0.1.0",
        ApiVersion.CONTRACT,
        Instant.now().toString());
  }

  private static ServerDiscovery withToken(ServerDiscovery discovery, String token) {
    return new ServerDiscovery(
        discovery.format(),
        discovery.pid(),
        discovery.host(),
        discovery.port(),
        token,
        discovery.version(),
        discovery.contract(),
        discovery.startedAt());
  }

  static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      exchange.getResponseBody().write(bytes);
    }
    exchange.close();
  }
}
