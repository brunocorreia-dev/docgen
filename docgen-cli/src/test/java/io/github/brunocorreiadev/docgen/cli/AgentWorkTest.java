package io.github.brunocorreiadev.docgen.cli;

import static io.github.brunocorreiadev.docgen.cli.TaskCommandTest.shortId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import io.github.brunocorreiadev.docgen.cli.core.ServerCore;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The CLI with the real agents: planning through the real engine with its fake provider, in process
 * and through a server, and Ctrl+C in both.
 */
@Timeout(120)
class AgentWorkTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private static final String AUTOSTART = "docgen.agents.autostart";
  private static final String ENGINE = "docgen.engine.command";
  private static final Duration GRACE = Duration.ofSeconds(15);

  @TempDir Path temp;
  private Path repository;
  private String previousAutostart;

  @BeforeEach
  void agentsOn() throws Exception {
    previousAutostart = System.getProperty(AUTOSTART);
    System.setProperty(AUTOSTART, "true");
    repository = Files.createDirectories(temp.resolve("shop"));
    Files.writeString(repository.resolve("README.md"), "# Shop\n");
  }

  @AfterEach
  void restore() {
    System.clearProperty(ENGINE);
    if (previousAutostart == null) {
      System.clearProperty(AUTOSTART);
    } else {
      System.setProperty(AUTOSTART, previousAutostart);
    }
  }

  private Path data() {
    return temp.resolve("data");
  }

  private CliRunner cli() {
    return new CliRunner(repository)
        .env(CliContext.DATA_DIR_ENV, data().toString())
        .env("NO_COLOR", "1");
  }

  private static void engine(List<String> command) {
    System.setProperty(ENGINE, String.join(",", command));
  }

  /** The engine of docgen-ai, as the backend's tests run it. */
  private static List<String> fakeProviderEngine() {
    Path venv = Path.of("").toAbsolutePath().getParent().resolve("docgen-ai").resolve(".venv");
    Path python =
        Files.isDirectory(venv.resolve("Scripts"))
            ? venv.resolve("Scripts").resolve("python.exe")
            : venv.resolve("bin").resolve("python");
    if (!Files.isRegularFile(python)) {
      if ("true".equals(System.getenv("DOCGEN_REQUIRE_ENGINE"))) {
        fail("no engine environment at " + venv);
      }
      assumeTrue(false, "no engine environment at " + venv);
    }
    return List.of(python.toString(), "-m", "docgen_ai", "--fake-provider");
  }

  @Test
  void plansInProcessAndThroughAServerAlike() throws Exception {
    engine(fakeProviderEngine());
    Result here;
    try (InProcessCore core = InProcessCore.open(data())) {
      AgentsByHand.project(core, repository);
      here = cli().sharedCore(core).run("plan", "Describe the shop", "--model", "fake-model");
    }
    Result there;
    try (ServerCore server = ServerCore.start(data(), 0)) {
      there = cli().run("plan", "Describe the shop", "--model", "fake-model");
    }

    assertThat(here.exitCode()).as(here.err()).isZero();
    assertThat(here.err()).contains("Gathering what the task needs...", "Planning...");
    assertThat(here.err()).contains("  list_files: ");
    assertThat(here.out()).contains("Plan v1 for task ", "README.md", "Approve: docgen plan");
    assertThat(there.exitCode()).as(there.err()).isZero();
    assertThat(withoutIds(there.out())).isEqualTo(withoutIds(here.out()));
    assertThat(withoutIds(there.err())).isEqualTo(withoutIds(here.err()));
  }

  /**
   * The whole way with the real agents: request, plan, approval, a change read as a diff, a
   * verification that runs. The person answers yes to the change and to the command.
   */
  @Test
  void executesInProcessAndThroughAServerAlike() throws Exception {
    engine(fakeProviderEngine());
    Path java = Path.of(System.getProperty("java.home"), "bin", "java");
    List<String> declare =
        List.of(
            "project", "command", "add", "check", "--verify", "--", java.toString(), "-version");
    Result here;
    try (InProcessCore core = InProcessCore.open(data())) {
      AgentsByHand.project(core, repository);
      assertThat(cli().sharedCore(core).run(declare.toArray(String[]::new)).exitCode()).isZero();
      here = planAndExecute(() -> cli().sharedCore(core));
    }
    assertThat(Files.readString(repository.resolve("README.md")))
        .isEqualTo("# Shop\n\nChanged by the fake provider.\n");
    Files.writeString(repository.resolve("README.md"), "# Shop\n");
    Result there;
    try (ServerCore server = ServerCore.start(data(), 0)) {
      rejectTheProposal(here.out()); // or the next task would find it and propose nothing
      there = planAndExecute(this::cli);
    }

    assertThat(here.exitCode()).as(here.err()).isZero();
    assertThat(here.out())
        .containsSubsequence(
            "Operation 1 of task",
            "+Changed by the fake provider.",
            "Verification, after the last step",
            "is COMPLETED",
            "modify README.md (+2 -0)",
            "run check (exit code 0",
            "Review 1 of task",
            "Proposed for the project's memory");
    assertThat(here.err()).contains("  read_file: README.md", "The command check");
    assertThat(there.exitCode()).as(there.err()).isZero();
    assertThat(withoutTimes(there.out())).isEqualTo(withoutTimes(here.out()));
    assertThat(Files.readString(repository.resolve("README.md"))).contains("fake provider");
  }

  @Test
  void analyzesInProcessAndThroughAServerAlike() throws Exception {
    engine(fakeProviderEngine());
    String[] analyze = {"analyze", "--model", "fake-model", "--output", "json"};
    Result here;
    try (InProcessCore core = InProcessCore.open(data())) {
      AgentsByHand.project(core, repository);
      here = cli().sharedCore(core).run(analyze);
    }
    Result there;
    Result summary;
    try (ServerCore server = ServerCore.start(data(), 0)) {
      there = cli().run(analyze); // The server starts its engine for it.
      summary = cli().run("architecture", "--summary", "--model", "fake-model");
    }

    assertThat(here.exitCode()).as(here.err()).isZero();
    assertThat(there.exitCode()).as(there.err()).isZero();
    JsonNode report = JSON.readTree(there.out());
    assertThat(report.at("/narrative/summary").asString()).isNotBlank();
    assertThat(report.at("/context/included/0/path").asString()).isEqualTo("README.md");
    assertThat(withoutIdentity(there)).isEqualTo(withoutIdentity(here));
    assertThat(summary.exitCode()).as(summary.err()).isZero();
    assertThat(summary.out()).contains("By fake-model on ");
  }

  /** A report without what sets two analyses of the same files apart. */
  private static JsonNode withoutIdentity(Result analysis) {
    return ((ObjectNode) JSON.readTree(analysis.out()))
        .remove(List.of("id", "operationId", "createdAt"));
  }

  /** Decides, as the user would, on the note the Memory Agent proposed at the end of a task. */
  private void rejectTheProposal(String end) {
    Matcher note = Pattern.compile("(?m)^  ([0-9a-f]{8})  DECISION  ").matcher(end);
    assertThat(note.find()).as(end).isTrue();
    Result rejected = cli().run("memory", "reject", note.group(1), "--yes");
    assertThat(rejected.exitCode()).as(rejected.err()).isZero();
  }

  private static Result planAndExecute(Supplier<CliRunner> cli) {
    assertThat(cli.get().run("project", "allow-writes").exitCode()).isZero();
    assertThat(cli.get().run("project", "command", "enable").exitCode()).isZero();
    Result plan = cli.get().run("plan", "Describe the shop", "--model", "fake-model");
    assertThat(plan.exitCode()).as(plan.err()).isZero();
    Matcher id = Pattern.compile("for task ([0-9a-f]{8})").matcher(plan.out());
    assertThat(id.find()).isTrue();
    Result approved = cli.get().run("plan", "approve", id.group(1), "--version", "1");
    assertThat(approved.out()).contains("Next: docgen execute " + id.group(1));
    return cli.get().terminal(true).run("execute", id.group(1));
  }

  private static String withoutTimes(String text) {
    return withoutIds(text).replaceAll(" after [0-9.]+ s", "");
  }

  @Test
  void ctrlCInProcessInterruptsTheTaskWhichCanBeResumed() throws Exception {
    engine(SilentEngine.command());
    try (InProcessCore core = InProcessCore.open(data())) {
      AgentsByHand.project(core, repository);
      Interrupted run =
          interruptWhilePlanning(cli().sharedCore(core), core.service(TaskService.class));

      assertThat(run.exitCode()).isEqualTo(ExitCodes.INTERRUPTED);
      TaskInfo task = core.service(TaskService.class).get(run.task().id());
      assertThat(task.state()).isEqualTo(TaskState.FAILED);
      assertThat(task.failure().code()).isEqualTo(TaskWorkflow.INTERRUPTED);
      assertThat(run.err())
          .containsOnlyOnce("Stopped working on task " + shortId(task.id()))
          .contains("docgen task resume " + shortId(task.id()));
    }
  }

  @Test
  void ctrlCThroughAServerOnlyStopsFollowing() throws Exception {
    engine(SilentEngine.command());
    try (ServerCore server = ServerCore.start(data(), 0)) {
      AgentsByHand.project(server, repository);
      TaskService tasks = server.service(TaskService.class);

      Interrupted run = interruptWhilePlanning(cli(), tasks);

      String id = shortId(run.task().id());
      assertThat(run.exitCode()).isEqualTo(ExitCodes.INTERRUPTED);
      assertThat(run.err()).containsOnlyOnce("the server goes on with it");
      assertThat(tasks.get(run.task().id()).state()).isEqualTo(TaskState.PLANNING);
      assertThat(cli().run("agent", "status").out())
          .containsSubsequence("planner", "BUSY", id, "Describe the shop");
      assertThat(cli().run("task", "cancel", id, "--yes").exitCode()).isZero();
      assertThat(tasks.get(run.task().id()).state()).isEqualTo(TaskState.CANCELLED);
    }
  }

  private record Interrupted(TaskInfo task, int exitCode, String err) {}

  /** Runs {@code docgen plan}, and Ctrl+C once the Planner waits for the engine. */
  private static Interrupted interruptWhilePlanning(CliRunner cli, TaskService tasks)
      throws Exception {
    StringWriter err = new StringWriter();
    CliContext context = cli.context(new PrintWriter(new StringWriter()), new PrintWriter(err));
    CompletableFuture<Integer> exitCode =
        CompletableFuture.supplyAsync(
            () -> Cli.run(context, "plan", "Describe the shop", "--model", "m"));
    await(() -> err.toString().contains("Planning..."));
    long asked = System.nanoTime();
    context.interrupt(GRACE);
    int code = exitCode.get(GRACE.toSeconds(), TimeUnit.SECONDS);
    assertThat(Duration.ofNanos(System.nanoTime() - asked)).isLessThan(GRACE);
    return new Interrupted(
        tasks.list(TaskQuery.firstPage()).items().getFirst(), code, err.toString());
  }

  private static void await(BooleanSupplier condition) {
    long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
    while (!condition.getAsBoolean()) {
      assertThat(System.nanoTime()).as("waited too long").isLessThan(deadline);
      AgentsByHand.pause();
    }
  }

  /** Two runs make two tasks: their ids are the only difference allowed. */
  private static String withoutIds(String text) {
    return text.replaceAll("\\b[0-9a-f]{8}\\b", "<id>");
  }
}
