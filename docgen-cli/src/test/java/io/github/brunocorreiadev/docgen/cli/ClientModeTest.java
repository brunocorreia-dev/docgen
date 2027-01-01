package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.memory.NoteState;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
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
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/**
 * The CLI's choice between a running {@code docgen serve} and the Core in its own process (D-30,
 * ADR 0013), through the real command tree.
 *
 * <p>The runner's default Core opener fails the test, so a command that passes with it was served
 * by the server and never started Spring here.
 */
@Timeout(120)
class ClientModeTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String TOKEN = "t".repeat(43);
  private static final Duration GRACE = Duration.ofSeconds(10);

  @TempDir Path temp;

  private final List<AutoCloseable> resources = new ArrayList<>();

  @AfterEach
  void closeResources() throws Exception {
    TestEngine.forget();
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
  void theEngineThatTheServerHasNotStartedYetIsNotShownAsAFailure() {
    System.setProperty(TestEngine.COMMAND, String.join(",", SilentEngine.command()));
    resources.add(ServerCore.start(data(), 0));

    for (String command : List.of("status", "workspace")) {
      Result result = client().run(command);

      assertThat(result.exitCode()).as(result.err()).isZero();
      assertThat(result.out())
          .as(command)
          .containsSubsequence(
              "engine",
              "DOWN",
              "Not running.",
              "The local server starts the engine when a command needs it.");
    }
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
    // Cancelled, because it must be the same task on both sides: one left in CREATED is recovered
    // as interrupted when the Core opens again.
    UUID unplanned = server.service(TaskService.class).create(project, "Never planned").id();
    server.service(TaskService.class).cancel(unplanned);
    UUID approved = waitingForPlan(server, project);
    server.service(TaskService.class).approve(approved, ApprovalKind.PLAN, 1);
    String approvedId = approved.toString().substring(0, 8);
    String plannedId = planned.toString().substring(0, 8);
    String unplannedId = unplanned.toString().substring(0, 8);

    // Answers and refusals: every one must be the same, whichever side produced it.
    List<List<String>> commands =
        List.of(
            List.of("project", "list"),
            List.of("project", "recent"),
            List.of("project", "summary", "billing"),
            List.of("workspace"),
            List.of("project", "inspect", "billing"),
            List.of("task", "list"),
            List.of("task", "list", "--state", "WAITING_APPROVAL"),
            List.of("task", "show", plannedId),
            List.of("task", "history", plannedId),
            List.of("task", "report", plannedId),
            List.of("task", "report", unplannedId, "-o", "json"),
            List.of("plan", "show", plannedId),
            List.of("plan", "show", unplannedId),
            List.of("plan", "approve", plannedId, "--version", "7"),
            List.of("task", "resume", unplannedId),
            List.of("operation", "list", plannedId),
            List.of("operation", "show", plannedId, "1"),
            List.of("operation", "approve", plannedId, "1"),
            List.of("execute", plannedId),
            List.of("execute", unplannedId),
            List.of("execute", approvedId),
            List.of("project", "command", "list", "--project", "billing"),
            List.of("project", "command", "add", "lint", "--project", "billing", "--", "make"),
            List.of("project", "command", "list", "--project", "billing"),
            List.of("project", "command", "enable", "--project", "billing"),
            List.of(
                "project",
                "command",
                "add",
                "t",
                "--project",
                "billing",
                "--",
                "password=aaaa-bbbb"),
            List.of("project", "command", "remove", "lint", "--project", "billing"),
            List.of("project", "command", "remove", "gone", "--project", "billing"),
            List.of("project", "command", "disable", "--project", "billing"),
            List.of("agent", "list"),
            List.of("agent", "status"),
            List.of("plan", "Add a test", "--project", "billing"),
            List.of("plan", "Add a test", "--project", "billing", "--model", "no spaces"),
            List.of("plan", "Add a \u0007 test", "--project", "billing", "--model", "m"),
            // The map is stored: the second side reads the one the first computed, date included.
            List.of("architecture", "billing"),
            List.of("architecture", "billing", "-o", "json"),
            List.of("architecture", "billing", "--dependencies"),
            List.of("project", "search", "class", "App", "--project", "billing"),
            List.of("project", "search", "app", "--project", "billing", "-o", "json"),
            List.of("project", "search", "...", "--project", "billing"),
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
        // Each side declares its own command, a moment apart.
        String unlike = command.contains("command") ? "(\"updatedAt\" : )\"[^\"]*\"" : "(?!)()";
        assertThat(withoutCheckTimes(there.out()).replaceAll(unlike, "$1"))
            .as("standard output of %s", command)
            .isEqualTo(withoutCheckTimes(here.out()).replaceAll(unlike, "$1"));
        assertThat(there.err()).as("standard error of %s", command).isEqualTo(here.err());
        assertThat(there.exitCode()).as("exit code of %s", command).isEqualTo(here.exitCode());
      }
    }
    // The refusals above are real ones, not the same failure twice.
    assertThat(remote.get(List.of("plan", "show", unplannedId)).exitCode())
        .isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(remote.get(List.of("plan", "approve", plannedId, "--version", "7")).exitCode())
        .isEqualTo(ExitCodes.CONFLICT);
    assertThat(remote.get(List.of("execute", approvedId)).err()).contains("does not allow DocGen");
  }

  @Test
  void memoryCommandsGiveTheSameAnswersThroughTheServerAsInProcess() throws Exception {
    Path repository = repository("billing");
    Path vault = Files.createDirectories(temp.resolve("vault"));
    ServerCore server = ServerCore.start(data(), 0);
    resources.add(server);
    UUID project =
        server.service(ProjectService.class).create("billing", repository.toString()).id();
    MemoryService memory = server.service(MemoryService.class);
    String preference =
        memory
            .create(
                new NoteContent(
                    MemoryCategory.PREFERENCE, null, "Prefer records", "Use records for DTOs."))
            .info()
            .id()
            .toString();
    memory.create(
        new NoteContent(
            MemoryCategory.DECISION, project, "Records for events", "Events are records."));
    String proposal =
        memory
            .agentWrite(
                new NoteContent(
                    MemoryCategory.CONVENTION, null, "Name tests by behavior", "Say what it does."),
                null)
            .info()
            .id()
            .toString();
    String pref = preference.substring(0, 8);
    String prop = proposal.substring(0, 8);

    // Answers and refusals: the memory's own (Core) and the CLI's checks made before the gateway.
    List<List<String>> commands =
        List.of(
            List.of("memory", "status"),
            List.of("memory", "list"),
            List.of("memory", "list", "--pending"),
            List.of("memory", "list", "--category", "DECISION", "--project", "billing"),
            List.of("memory", "search", "records"),
            List.of("memory", "search", "records", "--project", "billing", "--limit", "5"),
            List.of("memory", "show", pref),
            List.of("memory", "show", prop),
            List.of("memory", "show", "00000000-0000-4000-8000-000000000000"),
            List.of("memory", "show", "zz"),
            List.of(
                "memory",
                "add",
                "--category",
                "PREFERENCE",
                "--title",
                "Prefer records",
                "--body",
                "again"),
            List.of(
                "memory",
                "add",
                "--category",
                "PREFERENCE",
                "--project",
                "billing",
                "--title",
                "Global",
                "--body",
                "text"),
            List.of("memory", "edit", pref, "--body", "new", "--base-hash", "a".repeat(64)),
            List.of("memory", "edit", prop, "--body", "new"),
            List.of("memory", "approve", pref),
            List.of("memory", "reject", pref, "--yes"),
            List.of("memory", "sync"),
            List.of("memory", "disconnect", "--yes"),
            List.of("memory", "connect", temp.resolve("missing").toString()),
            List.of("memory", "connect", vault.toString(), "--include-folder", "../outside"),
            List.of(
                "memory",
                "add",
                "--category",
                "PREFERENCE",
                "--title",
                "A \u0007 title",
                "--body",
                "text"),
            List.of("memory", "list", "--limit", "0"));
    Map<List<String>, Result> remote = runAll(client(), commands);
    server.close();

    try (InProcessCore core = InProcessCore.open(data())) {
      Map<List<String>, Result> local = runAll(client().sharedCore(core), commands);
      for (List<String> command : commands) {
        Result there = remote.get(command);
        Result here = local.get(command);
        assertThat(there.out()).as("standard output of %s", command).isEqualTo(here.out());
        assertThat(there.err()).as("standard error of %s", command).isEqualTo(here.err());
        assertThat(there.exitCode()).as("exit code of %s", command).isEqualTo(here.exitCode());
      }
    }
    // The refusals are the Core's, mapped on each side, not one failure repeated.
    Map<List<String>, Integer> expected = new LinkedHashMap<>();
    expected.put(commands.get(8), ExitCodes.NOT_FOUND);
    expected.put(commands.get(10), ExitCodes.CONFLICT);
    expected.put(commands.get(11), ExitCodes.USAGE);
    expected.put(commands.get(12), ExitCodes.CONFLICT);
    expected.put(commands.get(13), ExitCodes.CONFLICT);
    expected.put(commands.get(14), ExitCodes.CONFLICT);
    expected.put(commands.get(16), ExitCodes.CONFLICT);
    expected.put(commands.get(18), ExitCodes.USAGE);
    expected.put(commands.get(19), ExitCodes.USAGE);
    expected.forEach((command, exitCode) ->
        assertThat(remote.get(command).exitCode()).as("%s", command).isEqualTo(exitCode));
    assertThat(remote.get(commands.get(8)).err()).contains("No such note.");
    assertThat(remote.get(commands.get(10)).err()).contains("NOTE_EXISTS", preference);
    assertThat(remote.get(commands.get(12)).err()).contains("NOTE_CONFLICT");
    assertThat(remote.get(commands.get(14)).err()).contains("this note is not a proposal");
    assertThat(remote.get(commands.get(16)).err()).contains("VAULT_NOT_CONNECTED");
    assertThat(remote.get(commands.get(18)).err()).contains("path must be an existing directory");
    assertThat(remote.get(commands.get(19)).err()).contains("includedFolders");
  }

  @Test
  void memoryChangesTypedInTheCliAreMadeByTheServer() throws Exception {
    Path repository = repository("billing");
    Path vault = Files.createDirectories(temp.resolve("vault"));
    Files.createDirectories(vault.resolve("Notes"));
    Files.writeString(vault.resolve("Notes/Ideas.md"), "# Ideas\n\nCache the invoices.\n");
    ServerCore server = ServerCore.start(data(), 0);
    resources.add(server);
    server.service(ProjectService.class).create("billing", repository.toString());
    MemoryService memory = server.service(MemoryService.class);
    UUID kept =
        memory
            .agentWrite(
                new NoteContent(MemoryCategory.PRINCIPLE, null, "Small steps", "One at a time."),
                null)
            .info()
            .id();
    UUID dropped =
        memory
            .agentWrite(
                new NoteContent(MemoryCategory.PRINCIPLE, null, "Big bang", "All at once."), null)
            .info()
            .id();

    Result connected =
        client()
            .run("-o", "json", "memory", "connect", vault.toString(), "--include-folder", "Notes");
    assertThat(connected.exitCode()).as(connected.err()).isZero();
    assertThat(JSON.readTree(connected.out()).get("status").get("notes").get("folders").asLong())
        .isEqualTo(1);

    Result added =
        new CliRunner(repository)
            .env(CliContext.DATA_DIR_ENV, data().toString())
            .run(
                "-o",
                "json",
                "memory",
                "add",
                "--category",
                "DECISION",
                "--title",
                "Invoices are cached",
                "--body",
                "For an hour.");
    assertThat(added.exitCode()).as(added.err()).isZero();
    UUID note = UUID.fromString(JSON.readTree(added.out()).get("id").asString());

    Result edited =
        client().run("-o", "json", "memory", "edit", note.toString(), "--body", "For a day.");
    Result approved = client().run("-o", "json", "memory", "approve", kept.toString());
    Result rejected = client().run("-o", "json", "memory", "reject", dropped.toString(), "--yes");
    Result found = client().run("-o", "json", "memory", "search", "invoices");

    assertThat(edited.exitCode()).as(edited.err()).isZero();
    assertThat(approved.exitCode()).as(approved.err()).isZero();
    // 204 No Content through the server: the CLI prints the id it rejected.
    assertThat(rejected.exitCode()).as(rejected.err()).isZero();
    assertThat(JSON.readTree(rejected.out()).get("id").asString()).isEqualTo(dropped.toString());
    assertThat(found.exitCode()).as(found.err()).isZero();
    assertThat(JSON.readTree(found.out()).get("hits")).hasSize(2);

    // The DECISION note was written into the vault and is about the directory's project.
    assertThat(memory.get(note).body()).isEqualTo("For a day.");
    assertThat(memory.get(note).info().projectId()).isNotNull();
    assertThat(memory.get(note).info().path()).startsWith("DocGen/");
    assertThat(memory.get(kept).info().state()).isEqualTo(NoteState.ACTIVE);
    assertThat(memory.findByIdPrefix(dropped.toString(), 1)).isEmpty();

    Path written = vault.resolve(memory.get(note).info().path());
    Result disconnected = client().run("-o", "json", "memory", "disconnect", "--yes");
    assertThat(disconnected.exitCode()).as(disconnected.err()).isZero();
    assertThat(memory.status().vault()).isNull();
    // DocGen forgets the vault's notes; the files stay.
    assertThat(written).isRegularFile();
    assertThat(vault.resolve("Notes/Ideas.md")).isRegularFile();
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
    Result allowed = client().run("-o", "json", "project", "allow-writes", "billing");

    assertThat(approved.exitCode()).as(approved.err()).isZero();
    assertThat(cancelled.exitCode()).as(cancelled.err()).isZero();
    TaskService tasks = server.service(TaskService.class);
    assertThat(tasks.get(planned).state()).isEqualTo(TaskState.APPROVED);
    assertThat(tasks.get(created).state()).isEqualTo(TaskState.CANCELLED);
    assertThat(allowed.exitCode()).as(allowed.err()).isZero();
    assertThat(server.service(ProjectService.class).open(project).project())
        .matches(ProjectInfo::repositoryWriteAllowed);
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
