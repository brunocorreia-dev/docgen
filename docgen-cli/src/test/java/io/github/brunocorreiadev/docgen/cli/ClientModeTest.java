package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import io.github.brunocorreiadev.docgen.cli.core.ServerCore;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/**
 * The CLI's choice between a running {@code docgen serve} and the Core in its own process (D-30,
 * ADR 0013), through the real command tree.
 *
 * <p>The runner's default Core opener fails the test, so a command that passes with it was served
 * by the server and never started Spring here.
 */
class ClientModeTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String TOKEN = "t".repeat(43);
  private static final Duration GRACE = Duration.ofSeconds(10);

  @TempDir Path temp;

  private final List<AutoCloseable> resources = new ArrayList<>();

  @AfterEach
  void closeResources() throws Exception {
    for (AutoCloseable resource : resources.reversed()) {
      resource.close();
    }
  }

  private Path data() {
    return temp.resolve("data");
  }

  /** A CLI on {@link #data()} whose Core opener fails: it may only talk to a server. */
  private CliRunner client() {
    return new CliRunner(temp).env(CliContext.DATA_DIR_ENV, data().toString());
  }

  private Path repository(String name) throws IOException {
    Path repository = Files.createDirectories(temp.resolve(name));
    Files.writeString(repository.resolve("README.md"), "# " + name + "\n");
    Files.createDirectories(repository.resolve("src"));
    Files.writeString(repository.resolve("src/App.java"), "class App {}\n");
    return repository;
  }

  private static UUID waitingForPlan(ServerCore server, UUID project) {
    UUID task = server.service(TaskService.class).create(project, "Add a health endpoint").id();
    TaskWorkflow workflow = server.service(TaskWorkflow.class);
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
  void commandsGiveTheSameAnswersThroughTheServerAsInProcess() throws Exception {
    Path repository = repository("billing");
    ServerCore server = ServerCore.start(data(), 0);
    resources.add(server);
    String baseUrl = server.discovery().orElseThrow().baseUrl();

    Result added = client().run("-o", "json", "project", "add", repository.toString());
    assertThat(added.exitCode()).as(added.err()).isZero();
    UUID project = UUID.fromString(JSON.readTree(added.out()).get("id").asString());
    UUID planned = waitingForPlan(server, project);
    UUID created = server.service(TaskService.class).create(project, "Not planned yet").id();
    String plannedId = planned.toString().substring(0, 8);
    String createdId = created.toString().substring(0, 8);

    // Answers and refusals: every one must be the same, whichever side produced it.
    List<List<String>> commands =
        List.of(
            List.of("project", "list"),
            List.of("project", "inspect", "billing"),
            List.of("task", "list"),
            List.of("task", "list", "--state", "WAITING_APPROVAL"),
            List.of("task", "show", plannedId),
            List.of("task", "history", plannedId),
            List.of("plan", "show", plannedId),
            List.of("plan", "show", createdId),
            List.of("plan", "approve", plannedId, "--version", "7"),
            List.of("task", "resume", createdId),
            List.of("project", "inspect", "nothing"));
    Map<List<String>, Result> remote = runAll(client(), commands);

    Result status = client().run("status");
    assertThat(status.exitCode()).as(status.err()).isZero();
    assertThat(status.out()).contains("Server", baseUrl);

    server.close();
    assertThat(ServerDiscovery.file(DataDirectory.ensureCreated(data()))).doesNotExist();

    try (InProcessCore core = InProcessCore.open(data())) {
      Map<List<String>, Result> local = runAll(client().sharedCore(core), commands);
      for (List<String> command : commands) {
        Result there = remote.get(command);
        Result here = local.get(command);
        assertThat(withoutCheckTimes(there.out()))
            .as("standard output of %s", command)
            .isEqualTo(withoutCheckTimes(here.out()));
        assertThat(there.err()).as("standard error of %s", command).isEqualTo(here.err());
        assertThat(there.exitCode()).as("exit code of %s", command).isEqualTo(here.exitCode());
      }
    }
    // The refusals above are real ones, not the same failure twice.
    assertThat(remote.get(List.of("plan", "show", createdId)).exitCode())
        .isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(remote.get(List.of("plan", "approve", plannedId, "--version", "7")).exitCode())
        .isEqualTo(ExitCodes.CONFLICT);
  }

  private static Map<List<String>, Result> runAll(CliRunner cli, List<List<String>> commands) {
    Map<List<String>, Result> results = new LinkedHashMap<>();
    for (List<String> command : commands) {
      String[] args = new String[command.size() + 2];
      args[0] = "-o";
      args[1] = "json";
      for (int i = 0; i < command.size(); i++) {
        args[i + 2] = command.get(i);
      }
      results.put(command, cli.run(args));
    }
    return results;
  }

  /** The time of an inspection is the only field that differs between two identical reads. */
  private static String withoutCheckTimes(String json) {
    return json.replaceAll("\"(inspectedAt|checkedAt)\"\\s*:\\s*\"[^\"]*\"", "\"$1\": \"-\"");
  }

  @Test
  void decisionsTypedInTheCliAreMadeByTheServer() throws Exception {
    ServerCore server = ServerCore.start(data(), 0);
    resources.add(server);
    UUID project =
        server
            .service(ProjectService.class)
            .create("billing", repository("billing").toString())
            .id();
    UUID planned = waitingForPlan(server, project);
    UUID created = server.service(TaskService.class).create(project, "Not wanted").id();

    Result approved =
        client().run("-o", "json", "plan", "approve", planned.toString(), "--version", "1");
    Result cancelled = client().run("-o", "json", "task", "cancel", created.toString(), "--yes");

    assertThat(approved.exitCode()).as(approved.err()).isZero();
    assertThat(cancelled.exitCode()).as(cancelled.err()).isZero();
    TaskService tasks = server.service(TaskService.class);
    assertThat(tasks.get(planned).state()).isEqualTo(TaskState.APPROVED);
    assertThat(tasks.get(created).state()).isEqualTo(TaskState.CANCELLED);
  }

  @Test
  void commandsThatNeedTheCoreHereAreRefusedWhileAServerRuns() throws Exception {
    ServerCore server = ServerCore.start(data(), 0);
    resources.add(server);
    ServerDiscovery discovery = server.discovery().orElseThrow();

    Result init = client().core(InProcessCore::open).run("-o", "json", "init");

    assertThat(init.exitCode()).as(init.err()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(init.err()).contains("SERVER_RUNNING", discovery.baseUrl());
    assertThat(server.isRunning()).isTrue();
  }

  @Test
  void aFileLeftByADeadServerIsIgnoredAndRemoved() throws Exception {
    Path file = writeDiscovery(deadPid(), freePort(), ApiVersion.CONTRACT);

    Result list = client().core(InProcessCore::open).run("-o", "json", "project", "list");

    assertThat(list.exitCode()).as(list.err()).isZero();
    assertThat(JSON.readTree(list.out()).get("items").isEmpty()).isTrue();
    assertThat(file).doesNotExist();
  }

  @Test
  void aLivePidWithNothingListeningIsNotAServer() throws Exception {
    // This JVM is alive, as a reused PID would be, but nothing answers at the address.
    Path file = writeDiscovery(ProcessHandle.current().pid(), freePort(), ApiVersion.CONTRACT);

    Result list = client().core(InProcessCore::open).run("-o", "json", "project", "list");

    assertThat(list.exitCode()).as(list.err()).isZero();
    assertThat(file).doesNotExist();
  }

  @Test
  void aServerOfAnotherContractIsReportedAndNothingRunsHere() throws Exception {
    HttpServer fake = fakeServer(new CountDownLatch(0), new CountDownLatch(0));
    writeDiscovery(ProcessHandle.current().pid(), fake.getAddress().getPort(), "9.0.0");

    Result list = client().run("-o", "json", "project", "list");

    assertThat(list.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(list.err()).contains("SERVER_RUNNING", "9.0.0", ApiVersion.CONTRACT);
  }

  @Test
  void ctrlCStopsWaitingForTheServer() throws Exception {
    CountDownLatch arrived = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    HttpServer fake = fakeServer(arrived, release);
    writeDiscovery(ProcessHandle.current().pid(), fake.getAddress().getPort(), ApiVersion.CONTRACT);
    StringWriter err = new StringWriter();
    CliContext context =
        client().context(new PrintWriter(new StringWriter()), new PrintWriter(err));

    CompletableFuture<Integer> exitCode =
        CompletableFuture.supplyAsync(() -> Cli.run(context, "-o", "json", "project", "list"));
    assertThat(arrived.await(30, TimeUnit.SECONDS)).as("the request reached the server").isTrue();
    context.interrupt(GRACE);

    try {
      assertThat(exitCode.get(GRACE.toSeconds(), TimeUnit.SECONDS))
          .isEqualTo(ExitCodes.INTERRUPTED);
      assertThat(err.toString()).containsOnlyOnce("CANCELLED");
    } finally {
      release.countDown();
    }
  }

  /**
   * A server that answers the version check with {@code contract} of the discovery file and holds
   * every other request until {@code release}, after counting down {@code arrived}.
   */
  private HttpServer fakeServer(CountDownLatch arrived, CountDownLatch release) throws IOException {
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
    server.setExecutor(Executors.newCachedThreadPool());
    server.createContext(
        "/api/v1/system/version",
        exchange -> {
          String contract = ServerDiscovery.read(discoveryFile()).orElseThrow().contract();
          byte[] body =
              ("{\"application\":\"0.1.0\",\"apiContract\":\""
                      + contract
                      + "\",\"engineContract\":\"0.1.0\"}")
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.createContext(
        "/api/v1/",
        exchange -> {
          arrived.countDown();
          try {
            release.await(60, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          exchange.sendResponseHeaders(503, -1);
          exchange.close();
        });
    server.start();
    resources.add(() -> server.stop(0));
    resources.add(release::countDown);
    return server;
  }

  private Path discoveryFile() throws IOException {
    return ServerDiscovery.file(DataDirectory.ensureCreated(data()));
  }

  /** Writes the file a server of {@code contract} at {@code port} would, with {@code pid}. */
  private Path writeDiscovery(long pid, int port, String contract) throws IOException {
    Path file = discoveryFile();
    Files.createDirectories(file.getParent());
    ServerDiscovery discovery =
        new ServerDiscovery(
            ServerDiscovery.FORMAT,
            pid,
            "127.0.0.1",
            port,
            TOKEN,
            "0.1.0",
            contract,
            Instant.now().toString());
    Files.write(file, JSON.writeValueAsBytes(discovery));
    assertThat(ServerDiscovery.read(file)).contains(discovery);
    return file;
  }

  /** The PID of a process that has ended: a short-lived JVM, which exists on every platform. */
  private static long deadPid() throws Exception {
    String launcher = ProcessHandle.current().info().command().orElse("java");
    Process process = new ProcessBuilder(launcher, "-version").redirectErrorStream(true).start();
    process.getInputStream().transferTo(OutputStream.nullOutputStream());
    assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
    return process.pid();
  }

  /** A loopback port nothing listens on, the moment after this returns. */
  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      return socket.getLocalPort();
    }
  }
}
