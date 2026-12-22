package io.github.brunocorreiadev.docgen.backend.commands;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.commands.CommandResult.Outcome;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Real processes: no shell, a filtered environment, limits, and nothing left behind (ADR 0015). */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class CommandProcessTest {

  private static final Duration LONG = Duration.ofSeconds(50);

  @TempDir Path temp;

  private Path project;

  @BeforeEach
  void directory() throws IOException {
    project = Files.createDirectories(temp.resolve("a project")).toRealPath();
  }

  @Test
  void argumentsReachTheProgramAsTheyAreAndNoShellReadsThem() {
    CommandResult result = run("print", "$HOME", "a b", "x; echo y", "*", "`id`", "&& ls");

    assertThat(result.succeeded()).isTrue();
    assertThat(result.output().lines())
        .containsExactly("$HOME", "a b", "x; echo y", "*", "`id`", "&& ls", "in " + project);
  }

  @Test
  void theExitCodeAndTheErrorOutputAreKept() {
    CommandResult result = run("exit", "3");
    assertThat(result.outcome()).isEqualTo(Outcome.EXITED);
    assertThat(result.exitCode()).isEqualTo(3);
    assertThat(result.succeeded()).isFalse();
    assertThat(result.output()).contains("to the error output");
  }

  /** T-52. The test's own environment is not in our hands, so the rule is checked on both ends. */
  @Test
  void onlyVariablesABuildNeedsArePassedOn() {
    assertThat(run("env").output().lines())
        .isNotEmpty()
        // Added by the operating systems themselves to every process.
        .filteredOn(name -> !name.startsWith("__CF") && !name.startsWith("="))
        .allMatch(CommandEnvironment::isAllowed);
    for (String kept : List.of("PATH", "Path", "HOME", "JAVA_HOME", "LC_ALL", "SystemRoot")) {
      assertThat(CommandEnvironment.isAllowed(kept)).as(kept).isTrue();
    }
    for (String dropped :
        List.of(
            "GITHUB_TOKEN",
            "AWS_SECRET_ACCESS_KEY",
            "HTTPS_PROXY",
            "LD_PRELOAD",
            "JAVA_TOOL_OPTIONS",
            "MAVEN_OPTS",
            "SSH_AUTH_SOCK")) {
      assertThat(CommandEnvironment.isAllowed(dropped)).as(dropped).isFalse();
    }
  }

  @Test
  void aLongOutputKeepsItsEndAndSecretsAreMasked() {
    CommandResult flood = run("flood");
    assertThat(flood.cut()).isTrue();
    assertThat(flood.output()).startsWith("line ").endsWith("line 19999" + System.lineSeparator());
    assertThat(flood.output().length()).isLessThanOrEqualTo(CommandProcess.MAX_OUTPUT_BYTES);

    CommandResult secret = run("print", "password=aaaa-bbbb-cccc", "\u001B[31mred\u001B[0m");
    assertThat(secret.output()).doesNotContain("aaaa-bbbb-cccc", "\u001B").contains("red");
  }

  @Test
  void aCommandThatAsksGetsTheEndOfInput() {
    assertThat(run("ask").output()).startsWith("read -1");
  }

  @Test
  void theTimeoutEndsTheCommandAndWhatItStarted() throws Exception {
    Path pid = temp.resolve("pid");
    CommandProcess process =
        new CommandProcess(
            project, CommandFixture.line("family", pid.toString()), Duration.ofSeconds(4));
    CommandResult result = process.run();

    assertThat(result.outcome()).isEqualTo(Outcome.TIMED_OUT);
    assertThat(result.exitCode()).isNull();
    assertThat(pid).exists();
    assertGone(Long.parseLong(Files.readString(pid)));
  }

  @Test
  void aStopEndsItAtOnceAndOneBeforeTheStartKeepsItFromStarting() throws Exception {
    Path pid = temp.resolve("pid");
    CommandProcess process =
        new CommandProcess(project, CommandFixture.line("family", pid.toString()), LONG);
    CompletableFuture<CommandResult> running = CompletableFuture.supplyAsync(process::run);
    while (!Files.exists(pid) || Files.size(pid) == 0) {
      Thread.sleep(20);
    }
    process.stop();
    assertThat(running.get(20, TimeUnit.SECONDS).outcome()).isEqualTo(Outcome.STOPPED);
    assertGone(Long.parseLong(Files.readString(pid)));

    Path never = temp.resolve("never");
    CommandProcess early =
        new CommandProcess(project, CommandFixture.line("write", never.toString(), "x"), LONG);
    early.stop();
    assertThat(early.run().outcome()).isEqualTo(Outcome.STOPPED);
    assertThat(never).doesNotExist();
  }

  @Test
  void aChildLeftBehindDoesNotHoldTheResult() {
    CommandResult result = run("orphan");
    assertThat(result.succeeded()).isTrue();
    assertThat(result.output()).contains("done");
    assertThat(result.duration()).isLessThan(Duration.ofSeconds(30));
  }

  @Test
  void aProgramThatDoesNotExistIsAResultNotAnError() {
    for (String program : List.of("./no-such-script", "docgen-no-such-program")) {
      CommandResult result = new CommandProcess(project, List.of(program), LONG).run();
      assertThat(result.outcome()).as(program).isEqualTo(Outcome.NOT_STARTED);
      assertThat(result.output()).contains(program);
    }
  }

  @Test
  void aScriptOfTheProjectIsFoundFromTheProject() throws IOException {
    boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
    Path script = project.resolve(windows ? "build.cmd" : "build");
    Files.writeString(script, windows ? "@echo built\r\n" : "#!/bin/sh\necho built\n");
    script.toFile().setExecutable(true);
    CommandResult result =
        new CommandProcess(project, List.of("./" + script.getFileName()), LONG).run();
    assertThat(result.output()).startsWith("built");
    assertThat(result.succeeded()).isTrue();
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void onWindowsTheExtensionOfAProgramCanBeLeftOut() {
    List<String> line = new ArrayList<>(CommandFixture.line("print", "found"));
    line.set(0, line.getFirst().replaceFirst("\\.exe$", ""));
    CommandResult result = new CommandProcess(project, line, LONG).run();
    assertThat(result.output()).startsWith("found");
    assertThat(result.succeeded()).isTrue();
  }

  private CommandResult run(String... arguments) {
    return new CommandProcess(project, CommandFixture.line(arguments), LONG).run();
  }

  private static void assertGone(long pid) throws InterruptedException {
    for (int i = 0; i < 100; i++) {
      Optional<ProcessHandle> child = ProcessHandle.of(pid);
      if (child.isEmpty() || !child.get().isAlive()) {
        return;
      }
      Thread.sleep(50);
    }
    throw new AssertionError("process " + pid + " is still running");
  }
}
