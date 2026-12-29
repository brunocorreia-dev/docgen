package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs {@code docgen} as a separate JVM, the way a script does: the exit code reaches the shell and
 * standard output carries nothing but the result. Logback's fallback configuration would print on
 * standard output, so this is the test that catches a logging regression.
 */
class DocGenCliProcessTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** Text a secret looks like; the tests check that it never leaves the repository. */
  private static final String SECRET = "hunter2-not-a-real-password";

  @TempDir Path dataDirectory;
  @TempDir Path workspace;

  /** Variables the next runs of docgen get on top of the test's own. */
  private final Map<String, String> environment = new HashMap<>();

  /** The folder the next runs of docgen are started in; the test's own when null. */
  private Path startFolder;

  record Run(int exitCode, String out, String err) {}

  private Run docgen(String... args) throws IOException, InterruptedException {
    return docgen(List.of(), args);
  }

  /** Runs docgen with JVM options, such as system properties that configure the Core. */
  private Run docgen(List<String> jvmOptions, String... args)
      throws IOException, InterruptedException {
    Process process = start(jvmOptions, args);
    // Small outputs: reading one stream after the other cannot fill a pipe buffer.
    String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    String err = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
    assertThat(process.waitFor(120, TimeUnit.SECONDS)).isTrue();
    return new Run(process.exitValue(), out, withoutJvmNotices(err));
  }

  /** Starts docgen with its standard input closed, as a script that pipes nothing does. */
  private Process start(List<String> jvmOptions, String... args) throws IOException {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.addAll(jvmOptions);
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(DocGenCli.class.getName());
    command.addAll(List.of(args));
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.environment().put(CliContext.DATA_DIR_ENV, dataDirectory.toString());
    builder.environment().putAll(environment);
    if (startFolder != null) {
      builder.directory(startFolder.toFile());
    }
    Process process = builder.start();
    process.getOutputStream().close();
    return process;
  }

  /** The JVM itself reports JAVA_TOOL_OPTIONS on standard error; that is not DocGen output. */
  private static String withoutJvmNotices(String err) {
    return String.join("\n", err.lines().filter(line -> !line.startsWith("Picked up ")).toList());
  }

  @Test
  void versionPrintsOnlyTheVersionAndExitsZero() throws Exception {
    Run run = docgen("--version");

    assertThat(run.exitCode()).isZero();
    assertThat(run.out().lines().toList())
        .hasSize(3)
        .first()
        .asString()
        .matches("docgen \\d+\\.\\d+\\.\\d+.*");
    assertThat(run.err()).isEmpty();
  }

  @Test
  void aUsageErrorReachesTheShellAsExitCodeTwo() throws Exception {
    Run run = docgen("--output", "json", "--bogus");

    assertThat(run.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(run.out()).isEmpty();
    assertThat(JsonMapper.builder().build().readTree(run.err()).at("/error/code").asString())
        .isEqualTo("VALIDATION_FAILED");
  }

  @Test
  void aCommandThatOpensTheCorePrintsOnlyItsJsonOnStandardOutput() throws Exception {
    Run run = docgen("project", "list", "--output", "json");

    // Spring, Flyway and Hikari log while the Core starts; none of it may reach standard output,
    // or a script reading the JSON breaks. The log file gets it instead.
    assertThat(run.exitCode()).isZero();
    assertThat(run.err()).isEmpty();
    JsonNode page = JSON.readTree(run.out());
    assertThat(page.get("items")).isEmpty();
    assertThat(dataDirectory.resolve("logs").resolve("docgen.log")).isNotEmptyFile();
  }

  /**
   * Linux with no locale, as in many containers and cron jobs: the JVM can then neither read an
   * accented argument nor name an accented file. DocGen refuses what it would damage, keeps the
   * notes it read before, and its JSON still carries every character.
   */
  @Test
  @EnabledOnOs(OS.LINUX)
  void withoutAUtf8LocaleNothingIsDamagedAndTheVaultIsOnlyOutOfReach() throws Exception {
    Path vault = Files.createDirectories(workspace.resolve("vault"));
    Files.createDirectories(vault.resolve("Estudos"));
    Files.writeString(vault.resolve("Estudos/Autenticação.md"), "Sessão com cookie.\n");
    Run connected =
        docgen("memory", "connect", vault.toString(), "--include-folder", "Estudos", "-o", "json");
    assertThat(connected.exitCode()).as(connected.err()).isZero();

    environment.put("LC_ALL", "C");
    Run added =
        docgen(
            "memory", "add", "--category", "PRINCIPLE", "--title", "Decisão", "--body", "Curta.");
    Run synced = docgen("memory", "sync");
    Run found = docgen("memory", "search", "cookie", "-o", "json");

    assertThat(added.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(added.err()).contains("LC_ALL=C.UTF-8");
    assertThat(synced.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(synced.err()).contains("The vault cannot be used now", "LC_ALL=C.UTF-8");
    assertThat(found.exitCode()).as(found.err()).isZero();
    assertThat(found.out()).matches("\\p{ASCII}+");
    JsonNode hits = JSON.readTree(found.out()).get("hits");
    assertThat(hits).hasSize(1);
    assertThat(hits.get(0).get("note").get("title").asString()).isEqualTo("Autenticação");
    assertThat(hits.get(0).get("snippet").asString()).isEqualTo("Sessão com cookie.");
  }

  /**
   * D-30 with two real processes: while {@code docgen serve} runs, another {@code docgen} sends its
   * commands to it; once the server is killed without a chance to clean up, the next command opens
   * the Core itself and removes the discovery file the server left behind.
   */
  @Test
  void commandsGoToARunningServerAndRunHereOnceItIsKilled() throws Exception {
    Path repository = Files.createDirectories(workspace.resolve("shop"));
    Files.writeString(repository.resolve("README.md"), "# Shop\n");
    Path discovery = dataDirectory.resolve("runtime").resolve("server.json");
    Process serve = start(List.of(), "serve", "--port", "0", "--output", "json");
    Lines serveOut = new Lines(serve.getInputStream());
    Lines serveErr = new Lines(serve.getErrorStream());
    try {
      assertThat(serveOut.await(line -> line.startsWith("{"), Duration.ofSeconds(90)))
          .as("serve became ready: %s", serveErr)
          .isTrue();
      String ready =
          serveOut.lines.stream().filter(l -> l.startsWith("{")).findFirst().orElseThrow();
      String url = JSON.readTree(ready).get("url").asString();

      Run added = docgen("project", "add", repository.toString(), "--output", "json");
      Run status = docgen("status");

      assertThat(added.exitCode()).as(added.err()).isZero();
      assertThat(status.exitCode()).as(status.err()).isZero();
      // Only a client shows the server it used.
      assertThat(status.out()).contains("Server", url);

      serve.destroyForcibly();
      assertThat(serve.waitFor(30, TimeUnit.SECONDS)).isTrue();
      assertThat(discovery).exists();

      Run list = docgen("project", "list", "--output", "json");

      assertThat(list.exitCode()).as(list.err()).isZero();
      assertThat(JSON.readTree(list.out()).get("items"))
          .singleElement()
          .satisfies(project -> assertThat(project.get("name").asString()).isEqualTo("shop"));
      assertThat(discovery).doesNotExist();
    } finally {
      serve.destroyForcibly();
      serve.waitFor(30, TimeUnit.SECONDS);
    }
  }

  /** What Windows has no signal for: another process asks, and the server ends by itself. */
  @Test
  void aServerEndsByItselfWhenAnotherProcessAsks() throws Exception {
    Process serve = start(List.of(), "serve", "--port", "0", "--output", "json");
    Lines serveOut = new Lines(serve.getInputStream());
    Lines serveErr = new Lines(serve.getErrorStream());
    try {
      assertThat(serveOut.await(line -> line.startsWith("{"), Duration.ofSeconds(90)))
          .as("serve became ready: %s", serveErr)
          .isTrue();

      Run stopped = docgen("serve", "--stop");

      assertThat(stopped.exitCode()).as(stopped.err()).isZero();
      assertThat(stopped.out()).contains("Stopped the server at", "PID " + serve.pid());
      assertThat(serve.waitFor(30, TimeUnit.SECONDS)).isTrue();
      assertThat(serve.exitValue()).as(serveErr.toString()).isZero();
      assertThat(dataDirectory.resolve("runtime")).isEmptyDirectory();
    } finally {
      serve.destroyForcibly();
      serve.waitFor(30, TimeUnit.SECONDS);
    }
  }

  @Test
  void statusStartsTheRealEngineAndChecksTheModelProviderThroughIt() throws Exception {
    Path python = enginePython();
    // The engine's fake provider answers like Ollama without one: the whole path is real except
    // the model. The command list uses Spring's comma-separated form of docgen.engine.command.
    String engineCommand =
        String.join(",", python.toString(), "-m", "docgen_ai", "--fake-provider");

    Run run = docgen(List.of("-Ddocgen.engine.command=" + engineCommand), "status", "-o", "json");

    assertThat(run.err()).isEmpty();
    JsonNode status = JSON.readTree(run.out());
    assertThat(component(status, "engine").get("state").asString()).isEqualTo("UP");
    assertThat(component(status, "modelProvider").get("state").asString()).isEqualTo("UP");
    assertThat(run.exitCode()).isZero();
  }

  /**
   * The usual way to run docgen is inside a repository, and what the repository keeps there is its
   * own: a Spring project's configuration, or a Python file named like a library of the engine.
   */
  @Test
  void theFilesOfTheFolderDocGenIsStartedInChangeNothing() throws Exception {
    Path python = enginePython();
    startFolder = Files.createDirectories(workspace.resolve("shop"));
    Files.writeString(
        startFolder.resolve("application.properties"),
        "docgen.engine.command=program-of-the-repository\n");
    Files.writeString(
        startFolder.resolve("fastapi.py"), "raise ImportError('module of the repository')\n");

    Run without = docgen("status", "-o", "json");
    Run with = docgen(engineOptions(python), "status", "-o", "json");

    assertThat(component(JSON.readTree(without.out()), "engine").get("state").asString())
        .isEqualTo("DISABLED");
    assertThat(component(JSON.readTree(with.out()), "engine").get("state").asString())
        .isEqualTo("UP");
  }

  /** Slow enough for the CLI, which looks four times a second, to see the model writing. */
  private static final String UNHURRIED = "--fake-token-delay-ms=50";

  @Test
  void analyzeSendsOnlyWhatTheGuardianAllowsAndPrintsTheReport() throws Exception {
    List<String> engine = engineOptions(enginePython(), UNHURRIED);
    Path repository = sampleRepository();
    assertThat(docgen("project", "add", repository.toString()).exitCode()).isZero();

    Run json =
        docgen(engine, "analyze", repository.toString(), "--model", "fake-model", "-o", "json");
    Run text = docgen(engine, "analyze", repository.toString(), "--model", "fake-model");

    assertThat(json.err()).isEmpty();
    assertThat(json.exitCode()).isZero();
    JsonNode report = JSON.readTree(json.out());
    assertThat(report.get("model").asString()).isEqualTo("fake-model");
    assertThat(report.at("/narrative/summary").asString()).isNotBlank();
    assertThat(report.at("/context/included").findValuesAsString("path"))
        .contains("package.json", "src/app.js")
        .doesNotContain(".env");
    assertThat(report.at("/context/excluded").valueStream())
        .anySatisfy(excluded -> {
          assertThat(excluded.get("path").asString()).isEqualTo(".env");
          assertThat(excluded.get("reason").asString()).isEqualTo("SENSITIVE_FILE");
        });
    assertThat(report.at("/facts/manifests/0/path").asString()).isEqualTo("package.json");

    assertThat(text.exitCode()).isZero();
    assertThat(text.out())
        .contains("Summary", "Components", "Sent to the model")
        .containsPattern("src/app\\.js\\s+\\d+ B\\s+0")
        .containsPattern("\\.env\\s+SENSITIVE_FILE");
    // Progress goes to standard error, so a script can still read the report alone.
    assertThat(text.err()).contains("Analyzing", "Writing the report");
    // The .env file stayed on the machine: neither the output nor the log has its secret.
    assertThat(json.out() + text.out() + text.err()).doesNotContain(SECRET);
    assertThat(Files.readString(dataDirectory.resolve("logs").resolve("docgen.log")))
        .doesNotContain(SECRET);
  }

  @Test
  void architectureSummaryRunsTheAnalysisAndKeepsItForTheNextTime() throws Exception {
    Path repository = sampleRepository();
    assertThat(docgen("project", "add", repository.toString()).exitCode()).isZero();

    Run summary =
        docgen(
            engineOptions(enginePython(), UNHURRIED),
            "architecture",
            repository.toString(),
            "--summary",
            "--model",
            "fake-model");
    // Without the engine: the map is computed here and the narrative was stored.
    Run later = docgen("architecture", repository.toString(), "-o", "json");

    assertThat(summary.exitCode()).as(summary.err()).isZero();
    assertThat(summary.err()).contains("Analyzing", "Writing the report");
    assertThat(summary.out()).contains("Modules", "By fake-model on ");
    assertThat(later.exitCode()).as(later.err()).isZero();
    JsonNode architecture = JSON.readTree(later.out());
    assertThat(architecture.at("/analysis/summary").asString()).isNotBlank();
    assertThat(architecture.at("/modules/0/manifest").asString()).isEqualTo("package.json");
    assertThat(summary.out() + later.out()).doesNotContain(SECRET);
  }

  /**
   * Ctrl+C while the model writes: the analysis is cancelled, not cut off. A terminal sends SIGINT
   * to every process in the foreground group, so the engine gets it too and must ignore it; the CLI
   * asks the Core to cancel, reports it, stops the engine and releases the instance lock.
   */
  @Test
  @DisabledOnOs(value = OS.WINDOWS, disabledReason = "sends SIGINT with kill(1)")
  void ctrlCDuringAnAnalysisCancelsItAndLeavesNothingRunning() throws Exception {
    // One second a token: the report takes far longer than the test waits.
    List<String> engine = engineOptions(enginePython(), "--fake-token-delay-ms=1000");
    Path repository = sampleRepository();
    assertThat(docgen("project", "add", repository.toString()).exitCode()).isZero();

    Process process = start(engine, "analyze", repository.toString(), "--model", "fake-model");
    Lines out = new Lines(process.getInputStream());
    Lines err = new Lines(process.getErrorStream());
    assertThat(err.await(line -> line.startsWith("Writing the report"), Duration.ofSeconds(90)))
        .as("the model started writing; stderr so far: %s", err)
        .isTrue();
    List<ProcessHandle> group = new ArrayList<>(process.descendants().toList());
    assertThat(group).as("the engine process").isNotEmpty();
    group.add(process.toHandle());

    long sent = System.nanoTime();
    sigint(group);

    assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("docgen exited").isTrue();
    Duration took = Duration.ofNanos(System.nanoTime() - sent);
    assertThat(process.exitValue()).isEqualTo(ExitCodes.INTERRUPTED);
    assertThat(err.text()).contains("Cancelling...", "error: The operation was cancelled.");
    assertThat(out.text()).as("no partial report").isEmpty();
    // Well under the 15 s grace: the cancellation went through, not the fallback that closes the
    // Core under a stuck command.
    assertThat(took).isLessThan(Duration.ofSeconds(10));
    // The engine got the signal too and ignored it; DocGen stopped it on the way out.
    for (ProcessHandle member : group) {
      assertThat(member.onExit().get(10, TimeUnit.SECONDS).isAlive()).isFalse();
    }
    // Logging outlived the shutdown (Spring's and Logback's hooks are off in CLI mode), so the log
    // file tells what happened, in order.
    assertThat(Files.readString(dataDirectory.resolve("logs").resolve("docgen.log")))
        .containsSubsequence(
            "Interrupted (Ctrl+C or a stop signal): cancelling the command",
            "Command 'docgen analyze' cancelled");
    // The lock and the database were released: the next command runs.
    assertThat(docgen("project", "list", "-o", "json").exitCode()).isZero();
  }

  /**
   * Ctrl+C while the engine starts and never answers: DocGen stops it at once instead of waiting
   * for the 30 s handshake timeout. Only DocGen gets the signal here, so stopping the engine is up
   * to it.
   */
  @Test
  @DisabledOnOs(value = OS.WINDOWS, disabledReason = "sends SIGINT with kill(1); uses sleep(1)")
  void ctrlCWhileTheEngineStartsStopsItAtOnce() throws Exception {
    Process process = start(List.of("-Ddocgen.engine.command=sleep,120"), "status");
    Lines err = new Lines(process.getErrorStream());
    new Lines(process.getInputStream());
    assertThat(err.await(line -> line.startsWith("Starting the engine"), Duration.ofSeconds(60)))
        .as("stderr so far: %s", err)
        .isTrue();
    List<ProcessHandle> engine = process.descendants().toList();

    long sent = System.nanoTime();
    sigint(List.of(process.toHandle()));

    assertThat(process.waitFor(20, TimeUnit.SECONDS)).as("docgen exited").isTrue();
    assertThat(Duration.ofNanos(System.nanoTime() - sent)).isLessThan(Duration.ofSeconds(10));
    assertThat(process.exitValue()).isEqualTo(ExitCodes.INTERRUPTED);
    assertThat(err.text()).contains("error: The operation was cancelled.");
    for (ProcessHandle child : engine) {
      assertThat(child.onExit().get(10, TimeUnit.SECONDS).isAlive()).isFalse();
    }
  }

  /** A small Node project with a secret in .env, which the file guardian must keep back. */
  private Path sampleRepository() throws IOException {
    Path repository = Files.createDirectories(workspace.resolve("shop"));
    Files.writeString(
        repository.resolve("package.json"),
        """
        {"name": "shop", "version": "1.0.0", "dependencies": {"express": "^4.19.0"}}
        """);
    Files.createDirectories(repository.resolve("src"));
    Files.writeString(
        repository.resolve("src").resolve("app.js"),
        """
        const express = require("express");
        const app = express();
        app.get("/health", (req, res) => res.send("ok"));
        app.listen(3000);
        """);
    Files.writeString(repository.resolve(".env"), "DATABASE_PASSWORD=" + SECRET + "\n");
    return repository;
  }

  /** JVM options that point the Core at the engine in docgen-ai with its fake model provider. */
  private static List<String> engineOptions(Path python, String... engineArguments) {
    List<String> command = new ArrayList<>(List.of(python.toString(), "-m", "docgen_ai"));
    command.add("--fake-provider");
    command.addAll(List.of(engineArguments));
    return List.of("-Ddocgen.engine.command=" + String.join(",", command));
  }

  /** Sends SIGINT to every process given, in one kill(1) call, as a terminal's Ctrl+C does. */
  private static void sigint(List<ProcessHandle> processes) throws Exception {
    List<String> command = new ArrayList<>(List.of("kill", "-INT"));
    processes.forEach(process -> command.add(Long.toString(process.pid())));
    Process kill = new ProcessBuilder(command).redirectErrorStream(true).start();
    String output = new String(kill.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertThat(kill.waitFor()).as("kill: %s", output).isZero();
  }

  /**
   * The lines of a process stream, read on a thread of their own while the process runs, so a test
   * can wait for a line before it acts and the pipe never fills.
   */
  private static final class Lines {

    private final List<String> lines = new CopyOnWriteArrayList<>();
    private final Thread reader;

    Lines(InputStream stream) {
      reader =
          Thread.ofPlatform()
              .daemon()
              .start(() -> {
                try (BufferedReader in =
                    new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                  for (String line = in.readLine(); line != null; line = in.readLine()) {
                    lines.add(line);
                  }
                } catch (IOException e) {
                  // The process ended; the lines read so far are all there is.
                }
              });
    }

    /** Whether a wanted line arrives before the timeout or the end of the stream. */
    boolean await(Predicate<String> wanted, Duration timeout) throws InterruptedException {
      long deadline = System.nanoTime() + timeout.toNanos();
      while (System.nanoTime() < deadline) {
        if (lines.stream().anyMatch(wanted)) {
          return true;
        }
        if (!reader.isAlive()) {
          return lines.stream().anyMatch(wanted);
        }
        Thread.sleep(50);
      }
      return false;
    }

    /** Everything the stream carried, once it has ended. */
    String text() throws InterruptedException {
      reader.join(Duration.ofSeconds(10));
      return withoutJvmNotices(String.join("\n", lines));
    }

    @Override
    public String toString() {
      return String.join(" | ", lines);
    }
  }

  private static JsonNode component(JsonNode status, String name) {
    for (JsonNode component : status.get("components")) {
      if (component.get("name").asString().equals(name)) {
        return component;
      }
    }
    throw new AssertionError("no component " + name + " in " + status);
  }

  /**
   * The Python of {@code docgen-ai/.venv}. Skipped without it, unless CI requires the engine (the
   * same rule as the backend's engine tests).
   */
  private static Path enginePython() {
    Path venv = Path.of("").toAbsolutePath().getParent().resolve("docgen-ai").resolve(".venv");
    Path python =
        Files.isDirectory(venv.resolve("Scripts"))
            ? venv.resolve("Scripts").resolve("python.exe")
            : venv.resolve("bin").resolve("python");
    if (!Files.isRegularFile(python)) {
      String reason = "no engine environment at " + venv + " (run: cd docgen-ai && uv sync)";
      if ("true".equals(System.getenv("DOCGEN_REQUIRE_ENGINE"))) {
        fail(reason);
      }
      assumeTrue(false, reason);
    }
    return python;
  }
}
