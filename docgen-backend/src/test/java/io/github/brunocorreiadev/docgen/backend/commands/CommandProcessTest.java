package io.github.brunocorreiadev.docgen.backend.commands;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.github.brunocorreiadev.docgen.backend.commands.CommandResult.Outcome;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
    // On Windows, the last two are not even names a file can have.
    for (String program :
        List.of("./no-such-script", "docgen-no-such-program", "no?such", "./no?such")) {
      CommandResult result = new CommandProcess(project, List.of(program), LONG).run();
      assertThat(result.outcome()).as(program).isEqualTo(Outcome.NOT_STARTED);
      assertThat(result.output()).contains(program);
    }
  }

  @Test
  void aScriptOfTheProjectIsFoundFromTheProject() throws IOException {
    script(project, "build.cmd");
    CommandResult result = new CommandProcess(project, List.of("./build.cmd", "built"), LONG).run();
    assertThat(result.output()).startsWith("built");
    assertThat(result.succeeded()).isTrue();
  }

  @Test
  void aBareNameIsTheProgramOfThePath() throws IOException {
    Path tools = Files.createDirectory(temp.resolve("user tools"));
    for (String file : List.of("python.exe", "python3.12.exe", "npm", "npm.cmd", "SETUP.CMD")) {
      Files.createFile(tools.resolve(file));
    }
    Map<String, String> files =
        Map.of(
            "python", "python.exe",
            "python.exe", "python.exe",
            "python3.12", "python3.12.exe",
            "npm.cmd", "npm.cmd",
            "SETUP.CMD", "SETUP.CMD");
    for (Map.Entry<String, String> file : files.entrySet()) {
      assertThat(onWindows(tools, file.getKey()).program())
          .as(file.getKey())
          .isEqualTo(tools.resolve(file.getValue()).toString());
    }
    // Only .exe can be left out, as in a program of the project.
    assertThatThrownBy(() -> onWindows(tools, "npm").program())
        .isInstanceOf(IOException.class)
        .hasMessage("no npm.exe in the PATH");
    // The other systems look only in the PATH.
    for (OperatingSystem os : List.of(OperatingSystem.LINUX, OperatingSystem.MACOS)) {
      assertThat(on(os, tools, "python").program()).as(os.name()).isEqualTo("python");
    }
  }

  @Test
  void onWindowsTheProgramOfThePathRunsInTheProject() throws IOException {
    Path tools = Files.createDirectory(temp.resolve("user tools"));
    script(tools, "build.cmd");
    CommandResult result = onWindows(tools, "build.cmd", "two words").run();
    assertThat(result.output().lines()).containsExactly("two words", "in " + project);
    assertThat(result.succeeded()).isTrue();
  }

  /** The system would find this one: in the PATH of the tests or beside their own JVM. */
  @Test
  void onWindowsAProgramThatIsNotInThePathDoesNotStart() {
    CommandResult result = onWindows(temp, "java", "-version").run();
    assertThat(result.outcome()).isEqualTo(Outcome.NOT_STARTED);
    assertThat(result.output()).isEqualTo("Could not start java: no java.exe in the PATH");
  }

  /** On Windows, {@code D:pom.xml} is relative to the folder DocGen was started in. */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void aPathRelativeToAnotherDriveIsNotOfTheProject() {
    Path here = Path.of("").toAbsolutePath();
    assumeFalse(here.getRoot().equals(project.getRoot()), "needs two drives");
    String drive = here.getRoot().toString().substring(0, 2);
    CommandResult result = new CommandProcess(project, List.of(drive + ".\\pom.xml"), LONG).run();
    assertThat(result.outcome()).isEqualTo(Outcome.NOT_STARTED);
    assertThat(result.output()).endsWith(": no such file");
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

  /** The rules of Windows, on every system: the variables are a parameter. */
  private CommandProcess onWindows(Path path, String... line) {
    return on(OperatingSystem.WINDOWS, path, line);
  }

  private CommandProcess on(OperatingSystem os, Path path, String... line) {
    return new CommandProcess(
        project, List.of(line), LONG, os, Map.of("PATH", path.toString())::get);
  }

  /** A script that prints its first argument and the folder it runs in. */
  private static void script(Path folder, String name) throws IOException {
    boolean windows = OperatingSystem.current() == OperatingSystem.WINDOWS;
    Path script = folder.resolve(name);
    Files.writeString(
        script,
        windows ? "@echo %~1\r\n@echo in %CD%\r\n" : "#!/bin/sh\necho \"$1\"\necho \"in $PWD\"\n");
    script.toFile().setExecutable(true);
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
