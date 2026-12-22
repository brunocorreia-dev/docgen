package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code docgen project command}: declaring what DocGen may run, and saying what that means. */
class ProjectCommandsTest {

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static CommandService commands;
  private static int projects;

  @TempDir Path workspace;
  private Path repository;
  private UUID project;

  @BeforeAll
  static void openCore() {
    core = InProcessCore.open(dataDirectory);
    commands = core.service(CommandService.class);
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  @BeforeEach
  void newProject() throws Exception {
    repository = Files.createDirectories(workspace.resolve("shop-" + projects++));
    project = AgentsByHand.project(core, repository);
  }

  private Result run(String... args) {
    return new CliRunner(repository).sharedCore(core).env("NO_COLOR", "1").run(args);
  }

  @Test
  void theWordsAfterTheDashesAreTheCommandAsTheyAre() throws Exception {
    // A file that exists: only then would Picocli put its content in place of the argument.
    String atFile = "@" + Files.writeString(workspace.resolve("args"), "clean deploy");
    Result added =
        run(
            "project",
            "command",
            "add",
            "test",
            "--verify",
            "--timeout",
            "90",
            "--",
            "./mvnw",
            "-q",
            "--debug",
            "-Dname=two words",
            "*.java",
            atFile);

    assertThat(added.exitCode()).as(added.err()).isZero();
    CommandInfo command = commands.policy(project).commands().getFirst();
    // --debug and @file belong to the program: neither DocGen nor Picocli may take them.
    assertThat(command.line())
        .containsExactly("./mvnw", "-q", "--debug", "-Dname=two words", "*.java", atFile);
    assertThat(command.timeout()).isEqualTo(Duration.ofSeconds(90));
    assertThat(command.verification()).isTrue();
    assertThat(command.preapproved()).isFalse();
    assertThat(added.out())
        .contains("./mvnw -q --debug \"-Dname=two words\" *.java " + atFile, "every time")
        .contains("Commands are off for this project");
    assertThat(added.err()).contains("not a sandbox");
  }

  @Test
  void commandsAreListedTurnedOnReplacedAndRemoved() throws Exception {
    assertThat(run("project", "command", "list").out()).contains("DocGen runs nothing");
    run("project", "command", "add", "lint", "--", "make", "lint");
    Result enabled = run("project", "command", "enable");
    assertThat(enabled.out()).contains("Commands are on");
    assertThat(enabled.err()).contains("not a sandbox");
    run("project", "command", "add", "lint", "--preapproved", "--", "make", "check");

    assertThat(run("project", "command", "list").out())
        .contains("lint", "10 minutes", "make check", "Commands are on")
        .doesNotContain("make lint");
    JsonNode policy =
        JsonMapper.builder()
            .build()
            .readTree(run("project", "command", "list", "-o", "json").out());
    assertThat(policy.at("/commands/0/preapproved").asBoolean()).isTrue();

    assertThat(run("project", "command", "disable").out()).contains("Commands are off");
    assertThat(run("project", "command", "remove", "lint").exitCode()).isZero();
    assertThat(commands.policy(project).commands()).isEmpty();
    Result missing = run("project", "command", "remove", "lint");
    assertThat(missing.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(missing.err()).contains("docgen project command list");
  }

  @Test
  void anUnclearOrUnsafeDeclarationIsRefused() {
    // Without the dashes DocGen would take --debug for itself and declare another command.
    Result noDashes = run("project", "command", "add", "test", "make", "--debug");
    assertThat(noDashes.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(noDashes.err()).contains("Put '--' before the program");
    assertThat(run("project", "command", "add", "test", "--").err()).contains("missing after");
    assertThat(run("project", "command", "add", "../x", "--", "make").exitCode())
        .isEqualTo(ExitCodes.USAGE);
    assertThat(run("project", "command", "remove", "../x").exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(run("project", "command", "add", "t", "--timeout", "0", "--", "make").err())
        .contains("--timeout");
    Result secret = run("project", "command", "add", "t", "--", "curl", "password=aaaa-bbbb-cccc");
    assertThat(secret.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(secret.err()).contains("looks like a secret").doesNotContain("aaaa-bbbb-cccc");
    assertThat(run("project", "command").exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(commands.policy(project).commands()).isEmpty();
  }
}
