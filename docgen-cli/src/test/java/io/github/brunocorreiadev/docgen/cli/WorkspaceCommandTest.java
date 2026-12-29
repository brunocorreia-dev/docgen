package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code docgen workspace} on the real Core; each test has a data directory of its own. */
class WorkspaceCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path workspace;
  private InProcessCore core;

  @BeforeEach
  void openCore() {
    core = InProcessCore.open(workspace.resolve("data"));
  }

  @AfterEach
  void closeCore() {
    core.close();
  }

  private CliRunner cli() {
    return new CliRunner(workspace).sharedCore(core).env("NO_COLOR", "1");
  }

  private static String shortId(UUID id) {
    return id.toString().substring(0, 8);
  }

  @Test
  void aNewUserReadsWhereToStart() {
    Result result = cli().run("workspace");

    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(result.out().lines()).containsSequence("Waiting for you", "Nothing.");
    assertThat(result.out())
        .contains("Projects (0)", "docgen project add <path>")
        .contains("no engine command or packaged engine found")
        .contains("0 notes, kept in DocGen's database")
        .doesNotContain("Last tasks", "can go on");
  }

  @Test
  void eachThingThatWaitsNamesTheCommandThatGoesOnWithIt() throws Exception {
    TaskService tasks = core.service(TaskService.class);
    AgentsByHand agents = new AgentsByHand(core);
    UUID project = AgentsByHand.project(core, Files.createDirectories(workspace.resolve("shop")));
    UUID toRead = tasks.create(project, "Add a health endpoint").id();
    agents.plan(toRead, AgentsByHand.oneStep("Expose the state"));
    UUID toExecute = tasks.create(project, "Rename the module").id();
    agents.plan(toExecute, AgentsByHand.oneStep("Rename it"));
    tasks.approve(toExecute, ApprovalKind.PLAN, 1);
    UUID stopped = tasks.create(project, "Fix the total").id();
    core.service(TaskWorkflow.class)
        .fail(stopped, TaskWorkflow.INTERRUPTED, "DocGen was closed", true, Actor.SYSTEM);
    UUID lost = tasks.create(project, "Nothing to do about it").id();
    core.service(TaskWorkflow.class).fail(lost, "SOME_CAUSE", "It is over", false, Actor.SYSTEM);
    core.service(MemoryService.class)
        .agentWrite(
            new NoteContent(MemoryCategory.DECISION, project, "Prices", "In cents."), toRead);

    Result text = cli().run("workspace");
    JsonNode found = JSON.readTree(cli().run("workspace", "-o", "json").out());

    assertThat(text.exitCode()).isZero();
    assertThat(text.out())
        .contains("docgen plan show " + shortId(toRead))
        .contains("docgen execute " + shortId(toExecute))
        .contains("docgen task resume " + shortId(stopped))
        .doesNotContain("docgen task resume " + shortId(lost))
        .contains("1 note proposed for the memory: docgen memory list --pending")
        .contains("Projects (1)", "Last tasks");
    assertThat(found.at("/waiting").valueStream().map(task -> task.get("id").asString()))
        .containsExactlyInAnyOrder(toRead.toString(), toExecute.toString());
    assertThat(found.at("/resumable").valueStream().map(task -> task.get("id").asString()))
        .containsExactly(stopped.toString());
    assertThat(found.at("/lastTasks").size()).isEqualTo(4);
    assertThat(found.at("/projects/0/project/id").asString()).isEqualTo(project.toString());
    assertThat(found.at("/memory/notes/proposed").asInt()).isEqualTo(1);
    assertThat(found.at("/status/projects").asInt()).isEqualTo(1);
  }
}
