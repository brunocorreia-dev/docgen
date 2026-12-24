package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandFixture;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.FileChange;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import io.github.brunocorreiadev.docgen.backend.executions.UnifiedDiff;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteState;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSource;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewService;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewVerdict;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The agents through the real engine process with its fake provider: the wire format, the budget
 * both sides must agree on, and an engine that is not there.
 */
class AgentsWithEngineTest {

  @TempDir Path temp;

  @Test
  void plansThroughTheEngine() throws IOException {
    try (BackendContext backend =
        AiTestBackend.start(temp.resolve("data"), BackendContext.AGENTS + "true")) {
      UUID project = project(backend, "# Shop\n");

      TaskInfo task = plan(backend, project, "Describe the shop in the README");

      assertThat(task.state())
          .as(String.valueOf(task.failure()))
          .isEqualTo(TaskState.WAITING_APPROVAL);
      assertThat(backend.bean(TaskService.class).plan(task.id()).steps().getFirst().files())
          .containsExactly("README.md");
      assertThat(backend.bean(AgentActivityLog.class).list(task.id(), 0, 100))
          .anySatisfy(line -> {
            assertThat(line.tool()).isEqualTo("list_files");
            assertThat(line.outcome()).isEqualTo(ToolOutcome.SUCCEEDED);
          });
    }
  }

  @Test
  void executesThroughTheEngineAlsoInTheSmallestWindow() throws IOException {
    try (BackendContext backend =
        AiTestBackend.start(temp.resolve("data"), BackendContext.AGENTS + "true")) {
      UUID project = project(backend, "# Shop\n" + "The shop sells books and pens.\n".repeat(400));
      backend.bean(ProjectService.class).setRepositoryWriteAllowed(project, true);
      backend.bean(SettingsService.class).set(Settings.AI_CONTEXT_WINDOW, "2048");
      TaskService tasks = backend.bean(TaskService.class);
      UUID id = plan(backend, project, "Describe the shop in the README").id();
      tasks.approve(id, ApprovalKind.PLAN, 1);

      ExecutionService executions = backend.bean(ExecutionService.class);
      executions.start(id);
      TaskInfo task = waitForUser(tasks, id);

      assertThat(task.state())
          .as(String.valueOf(task.failure()))
          .isEqualTo(TaskState.WAITING_APPROVAL);
      FileChange change = executions.changes(id, 1).getFirst();
      assertThat(UnifiedDiff.of(change.before(), change.after()).added()).isPositive();
      tasks.approve(id, ApprovalKind.OPERATION, 1);
      while ((task = waitForUser(tasks, id)).state() == TaskState.WAITING_APPROVAL) {
        tasks.approve(id, ApprovalKind.OPERATION, task.pendingApproval().version());
      }
      assertThat(task.state()).as(String.valueOf(task.failure())).isEqualTo(TaskState.COMPLETED);
      assertThat(Files.readString(temp.resolve("repo/README.md")))
          .startsWith("# Shop\n")
          .contains("Changed by the fake provider.")
          .endsWith("The shop sells books and pens.\n");
    }
  }

  /** Debugger, Reviewer and Documenter, in the smallest window and with a verification to fail. */
  @Test
  void theClosingAgentsWorkThroughTheEngineAlsoInTheSmallestWindow() throws IOException {
    try (BackendContext backend =
        AiTestBackend.start(temp.resolve("data"), BackendContext.AGENTS + "true")) {
      UUID project = project(backend, "# Shop\n" + "The shop sells books and pens.\n".repeat(400));
      write("src/app.py", "print('shop')\n");
      backend.bean(ProjectService.class).setRepositoryWriteAllowed(project, true);
      backend.bean(SettingsService.class).set(Settings.AI_CONTEXT_WINDOW, "2048");
      CommandService commands = backend.bean(CommandService.class);
      commands.declare(
          project,
          new CommandDraft("check", CommandFixture.line("exists", "fixed.txt"), 50, true, true));
      commands.setEnabled(project, true);
      TaskService tasks = backend.bean(TaskService.class);
      ExecutionService executions = backend.bean(ExecutionService.class);
      UUID id = plan(backend, project, "Describe the shop in the README").id();
      tasks.approve(id, ApprovalKind.PLAN, 1);
      executions.start(id);

      OperationInfo correction = null;
      TaskInfo task;
      while ((task = waitForUser(tasks, id)).state() == TaskState.WAITING_APPROVAL) {
        int number = task.pendingApproval().version();
        OperationInfo asked = executions.operation(id, number);
        if (asked.kind() == OperationKind.CORRECTION) {
          correction = asked;
          write("fixed.txt", ""); // What the check looks for.
        }
        tasks.approve(id, ApprovalKind.OPERATION, number);
      }

      assertThat(task.state()).as(String.valueOf(task.failure())).isEqualTo(TaskState.COMPLETED);
      assertThat(correction).as("the Debugger answered").isNotNull();
      assertThat(correction.correction().files()).containsExactly("README.md");
      ReviewInfo review = backend.bean(ReviewService.class).latest(id).orElseThrow();
      assertThat(review.failureMessage()).isNull();
      assertThat(review.verdict()).isEqualTo(ReviewVerdict.APPROVED);
      assertThat(review.findings())
          .extracting(Finding::source)
          .as("DocGen has nothing to add: it was verified, and all of it was shown")
          .containsOnly(FindingSource.MODEL);

      assertThat(backend.bean(MemoryService.class).agentNotes(id))
          .as("what the Memory Agent proposed")
          .isNotEmpty()
          .allMatch(note -> note.state() == NoteState.PROPOSED);

      // The plan of the fake provider only changes documentation, so the Documenter had no step.
      ProjectContext context = backend.bean(ProjectContext.class);
      AgentStep<ChangeDraft> documented =
          backend
              .bean(EngineAgentGateway.class)
              .documenterStep(
                  new AgentModelGateway.StepInput(
                      backend.bean(ProjectService.class).open(project).project(),
                      "Describe the shop",
                      "Shorter",
                      context.model(null),
                      context.contextWindow(),
                      List.of(),
                      List.of(new ContextItem(ContextItem.Kind.CHANGE, "modify src/app.py", "+x")),
                      1),
                  new AgentRun(id));
      assertThat(documented.outcome().files()).isEmpty();
    }
  }

  /** If the two sides counted differently, the engine would refuse the step: VALIDATION_ERROR. */
  @Test
  void aFullContextStillFitsTheSmallestWindow() throws IOException {
    try (BackendContext backend =
        AiTestBackend.start(temp.resolve("data"), BackendContext.AGENTS + "true")) {
      UUID project = project(backend, "# Shop\n" + "The shop sells books and pens.\n".repeat(400));
      for (int i = 0; i < 120; i++) {
        write(
            "docs/shop-books-" + i + ".md", "# Books " + i + "\n" + "shop books pens ".repeat(80));
      }
      backend.bean(SettingsService.class).set(Settings.AI_CONTEXT_WINDOW, "2048");

      TaskInfo task = plan(backend, project, "Describe the shop, its books and its pens");

      assertThat(task.state())
          .as(String.valueOf(task.failure()))
          .isEqualTo(TaskState.WAITING_APPROVAL);

      TaskInfo tooLong = plan(backend, project, "shop books ".repeat(600));
      assertThat(tooLong.failure().code()).isEqualTo(AgentFailure.CONTEXT_TOO_SMALL);
    }
  }

  @Test
  void withoutAnEngineTheTaskFailsAndCanBeResumed() throws IOException {
    try (BackendContext backend =
        BackendContext.start(
            temp.resolve("data"),
            BackendContext.AGENTS + "true",
            "--docgen.engine.autostart=false",
            "--docgen.engine.handshake-timeout=5s",
            "--docgen.engine.command=" + temp.resolve("no-engine"))) {
      UUID project = project(backend, "# Shop\n");
      backend.bean(SettingsService.class).set(Settings.AI_MODEL, "any");

      TaskInfo task = plan(backend, project, "Describe the shop");

      assertThat(task.state()).isEqualTo(TaskState.FAILED);
      assertThat(task.failure().code()).isEqualTo(EngineAgentGateway.ENGINE_UNAVAILABLE);
      assertThat(task.failure().recoverable()).isTrue();
    }
  }

  private TaskInfo plan(BackendContext backend, UUID project, String request) {
    TaskService tasks = backend.bean(TaskService.class);
    return waitForUser(tasks, backend.bean(Orchestrator.class).submit(project, request, null).id());
  }

  private static TaskInfo waitForUser(TaskService tasks, UUID id) {
    long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
    TaskInfo task = tasks.get(id);
    while (task.state() != TaskState.WAITING_APPROVAL && !task.state().isFinal()) {
      assertThat(System.nanoTime()).as("still " + task).isLessThan(deadline);
      try {
        Thread.sleep(50);
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
      task = tasks.get(id);
    }
    return task;
  }

  private UUID project(BackendContext backend, String readme) throws IOException {
    write("README.md", readme);
    return backend.bean(ProjectService.class).create("shop", temp.resolve("repo").toString()).id();
  }

  private void write(String path, String content) throws IOException {
    Path file = temp.resolve("repo").resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }
}
