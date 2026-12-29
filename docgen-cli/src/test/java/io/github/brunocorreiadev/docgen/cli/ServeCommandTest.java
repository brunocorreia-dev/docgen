package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen serve} with a real server: what it prints, what clients find, and that Ctrl+C
 * releases the port, the discovery file and the lock. Ctrl+C is simulated as in {@link
 * CliInterruptTest}: the test calls {@link CliContext#interrupt} on another thread.
 */
class ServeCommandTest {

  private static final Duration GRACE = Duration.ofSeconds(15);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path temp;

  /** A {@code docgen serve} running on its own thread, as in the real process. */
  private final class Serving implements AutoCloseable {
    final CliContext context;
    final StringWriter out = new StringWriter();
    final StringWriter err = new StringWriter();
    final CompletableFuture<Integer> exitCode;

    Serving(Path data, String... options) {
      context =
          new CliRunner(temp)
              .env(CliContext.DATA_DIR_ENV, data.toString())
              .context(new PrintWriter(out), new PrintWriter(err));
      String[] args = new String[options.length + 1];
      args[0] = "serve";
      System.arraycopy(options, 0, args, 1, options.length);
      exitCode = CompletableFuture.supplyAsync(() -> Cli.run(context, args));
    }

    /**
     * The discovery file, once the server is ready and the command has said so; fails if the
     * command ended first. The file comes a moment before the output: the server writes it while
     * Spring starts, the command prints once the start returns.
     */
    ServerDiscovery awaitReady(Path data) throws Exception {
      Path file = ServerDiscovery.file(DataDirectory.ensureCreated(data));
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
      while (System.nanoTime() < deadline) {
        assertThat(exitCode).as("serve ended early: %s", err).isNotDone();
        Optional<ServerDiscovery> discovery = ServerDiscovery.read(file);
        if (discovery.isPresent() && out.toString().contains("\n")) {
          return discovery.get();
        }
        Thread.sleep(50);
      }
      throw new AssertionError("The server did not become ready: " + err);
    }

    /** Ctrl+C: the hook's call, then the exit code the command returned. */
    int ctrlC() throws Exception {
      context.interrupt(GRACE);
      return exitCode.get(GRACE.toSeconds(), TimeUnit.SECONDS);
    }

    @Override
    public void close() throws Exception {
      if (!exitCode.isDone()) {
        ctrlC();
      }
    }
  }

  private static HttpResponse<String> get(ServerDiscovery server, String path, String token)
      throws IOException, InterruptedException {
    HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(server.baseUrl() + path));
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  @Test
  void servesTheApiUntilCtrlCAndThenReleasesTheDataDirectory() throws Exception {
    Path data = temp.resolve("data");
    ServerDiscovery discovery;
    try (Serving serve = new Serving(data, "--port", "0")) {
      discovery = serve.awaitReady(data);

      HttpResponse<String> version = get(discovery, "/api/v1/system/version", discovery.token());
      assertThat(version.statusCode()).isEqualTo(200);
      assertThat(JSON.readTree(version.body()).get("apiContract").asString())
          .isEqualTo(ApiVersion.CONTRACT);
      assertThat(get(discovery, "/api/v1/system/version", null).statusCode()).isEqualTo(401);

      assertThat(serve.out.toString())
          .contains("DocGen server running at " + discovery.baseUrl())
          .contains("PID", Long.toString(ProcessHandle.current().pid()))
          .contains("send their work to this server", "Press Ctrl+C")
          .doesNotContain(discovery.token());

      assertThat(serve.ctrlC()).isEqualTo(ExitCodes.INTERRUPTED);
      assertThat(serve.err.toString())
          .contains("Stopping the server...", "Server stopped.")
          .doesNotContain("CANCELLED");
    }

    assertThat(ServerDiscovery.file(DataDirectory.ensureCreated(data))).doesNotExist();
    try (ServerSocket again = new ServerSocket(discovery.port(), 1, loopback())) {
      assertThat(again.getLocalPort()).isEqualTo(discovery.port());
    }
    // The lock is free: a command can open the Core in process again.
    InProcessCore.open(data).close();
  }

  @Test
  void jsonOutputIsOneDocumentWithTheAddressAndNoToken() throws Exception {
    Path data = temp.resolve("data");
    try (Serving serve = new Serving(data, "--port", "0", "--output", "json")) {
      ServerDiscovery discovery = serve.awaitReady(data);

      String firstLine = serve.out.toString().lines().findFirst().orElseThrow();
      JsonNode ready = JSON.readTree(firstLine);
      assertThat(ready.get("url").asString()).isEqualTo(discovery.baseUrl());
      assertThat(ready.get("port").asInt()).isEqualTo(discovery.port());
      assertThat(ready.get("pid").asLong()).isEqualTo(discovery.pid());
      assertThat(ready.get("apiContract").asString()).isEqualTo(ApiVersion.CONTRACT);
      assertThat(serve.out.toString()).doesNotContain(discovery.token());

      assertThat(serve.ctrlC()).isEqualTo(ExitCodes.INTERRUPTED);
      // JSON output keeps standard error for errors only.
      assertThat(serve.err.toString()).isEmpty();
    }
  }

  /** As from another terminal: only the data directory is common to both. */
  private Result stop(Path data, String... options) {
    return new CliRunner(temp)
        .env(CliContext.DATA_DIR_ENV, data.toString())
        .run(
            Stream.concat(Stream.of("serve", "--stop"), Arrays.stream(options))
                .toArray(String[]::new));
  }

  @Test
  void anotherTerminalStopsTheServerWithoutEndingItsProcess() throws Exception {
    Path data = temp.resolve("data");
    try (Serving serve = new Serving(data, "--port", "0")) {
      ServerDiscovery discovery = serve.awaitReady(data);

      Result stopped = stop(data);

      assertThat(stopped.exitCode()).as(stopped.err()).isZero();
      assertThat(stopped.out())
          .contains("Stopped the server at " + discovery.baseUrl())
          .doesNotContain(discovery.token());
      // Its user asked for it: not an interruption, as Ctrl+C is.
      assertThat(serve.exitCode.get(GRACE.toSeconds(), TimeUnit.SECONDS)).isZero();
      assertThat(serve.err.toString()).contains("Server stopped.");
    }

    assertThat(DataDirectory.ensureCreated(data).runtimeDirectory()).isEmptyDirectory();
    InProcessCore.open(data).close();
    Result again = stop(data, "-o", "json");
    assertThat(again.exitCode()).isZero();
    assertThat(JSON.readTree(again.out()).get("stopped").asBoolean()).isFalse();
  }

  @Test
  void aRequestLeftForAnotherRunStopsNothing() throws Exception {
    Path data = temp.resolve("data");
    try (Serving serve = new Serving(data, "--port", "0", "-o", "json")) {
      ServerDiscovery discovery = serve.awaitReady(data);
      Path request = DataDirectory.ensureCreated(data).runtimeDirectory().resolve("stop");
      Files.writeString(request, discovery.pid() + " 2020-01-01T00:00:00Z");

      Thread.sleep(2500);
      assertThat(serve.exitCode).isNotDone();

      Result stopped = stop(data, "-o", "json");
      assertThat(stopped.exitCode()).as(stopped.err()).isZero();
      assertThat(JSON.readTree(stopped.out()).get("pid").asLong()).isEqualTo(discovery.pid());
      assertThat(serve.exitCode.get(GRACE.toSeconds(), TimeUnit.SECONDS)).isZero();
    }
  }

  @Test
  void aServerWithATaskAtWorkAsksBeforeItStops() throws Exception {
    Path data = temp.resolve("data");
    Path repository = Files.createDirectory(temp.resolve("shop"));
    try (Serving serve = new Serving(data, "--port", "0", "-o", "json")) {
      serve.awaitReady(data);
      CoreAccess core = serve.context.core();
      UUID project = AgentsByHand.project(core, repository);
      UUID task = core.service(TaskService.class).create(project, "Say two").id();
      core.service(TaskWorkflow.class).advance(task, TaskState.ANALYZING, "test");

      Result refused = stop(data, "--non-interactive");
      assertThat(refused.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
      assertThat(refused.err()).contains("1 task running there will stop");
      assertThat(serve.exitCode).isNotDone();

      assertThat(stop(data, "--yes").exitCode()).isZero();
    }
  }

  /** The PID of a file that a killed server left may be the one of any other program by now. */
  @Test
  void aProcessThatDoesNotProveToBeTheServerIsLeftAlone() throws Exception {
    Path data = temp.resolve("data");
    Path file = ServerDiscovery.file(DataDirectory.ensureCreated(data));
    int port;
    try (ServerSocket free = new ServerSocket(0, 1, loopback())) {
      port = free.getLocalPort();
    }
    Files.createDirectories(file.getParent());
    Files.writeString(
        file,
        JSON.writeValueAsString(
            new ServerDiscovery(
                ServerDiscovery.FORMAT,
                ProcessHandle.current().pid(),
                "127.0.0.1",
                port,
                "t".repeat(43),
                "0.1.0",
                ApiVersion.CONTRACT,
                "2026-01-01T00:00:00Z")));

    Result result = stop(data);

    assertThat(result.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    assertThat(result.err()).contains("does not answer", "Nothing was stopped");
    assertThat(file.resolveSibling("stop")).doesNotExist();
  }

  @Test
  void withoutDataThereIsNoServerToStopAndNothingIsCreated() {
    Path data = temp.resolve("data");

    Result result = stop(data);

    assertThat(result.exitCode()).isZero();
    assertThat(result.out()).contains("No DocGen server is running");
    assertThat(data).doesNotExist();
  }

  @Test
  void aSecondServerOnTheSameDataIsRefusedWithTheAddressOfTheFirst() throws Exception {
    Path data = temp.resolve("data");
    try (Serving first = new Serving(data, "--port", "0")) {
      ServerDiscovery discovery = first.awaitReady(data);

      Result second =
          new CliRunner(temp)
              .env(CliContext.DATA_DIR_ENV, data.toString())
              .run("--output", "json", "serve");

      assertThat(second.exitCode()).isEqualTo(ExitCodes.CONFLICT);
      assertThat(second.err())
          .contains("SERVER_RUNNING", discovery.baseUrl(), "PID " + discovery.pid());
      assertThat(first.exitCode).isNotDone();
    }
  }

  @Test
  void aPortTakenByAnotherProgramIsReportedAndReleasesTheLock() throws Exception {
    Path data = temp.resolve("data");
    try (ServerSocket taken = new ServerSocket(0, 1, loopback())) {
      Result result =
          new CliRunner(temp)
              .env(CliContext.DATA_DIR_ENV, data.toString())
              .run("--output", "json", "serve", "--port", Integer.toString(taken.getLocalPort()));

      assertThat(result.exitCode()).as(result.err()).isEqualTo(ExitCodes.CONFLICT);
      assertThat(result.err()).contains("PORT_IN_USE", "--port 0");
    }
    InProcessCore.open(data).close();
  }

  @Test
  void anInvalidPortIsAUsageErrorAndStartsNothing() {
    Path data = temp.resolve("data");
    Result result =
        new CliRunner(temp)
            .env(CliContext.DATA_DIR_ENV, data.toString())
            .run("--output", "json", "serve", "--port", "70000");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains("VALIDATION_FAILED", "70000");
    assertThat(data).doesNotExist();
  }

  private static InetAddress loopback() throws IOException {
    return InetAddress.getByName("127.0.0.1");
  }
}
