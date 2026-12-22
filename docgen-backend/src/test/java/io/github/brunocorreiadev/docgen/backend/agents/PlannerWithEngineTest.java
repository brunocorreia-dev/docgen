package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Planner through the real engine process with its fake provider: the wire format, the budget
 * both sides must agree on, and an engine that is not there.
 */
class PlannerWithEngineTest {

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
    UUID id = backend.bean(Orchestrator.class).submit(project, request, null).id();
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
