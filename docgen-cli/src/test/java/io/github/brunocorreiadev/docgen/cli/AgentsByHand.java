package io.github.brunocorreiadev.docgen.cli;

import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Does what the agents do, in the background and with no model, for tests that keep them off: a
 * command that follows a task waits for someone to work on it.
 */
final class AgentsByHand {

  private final TaskService tasks;
  private final TaskWorkflow workflow;

  AgentsByHand(CoreAccess core) {
    this.tasks = core.service(TaskService.class);
    this.workflow = core.service(TaskWorkflow.class);
  }

  /**
   * Waits for a task of the project to reach {@code state}, then works on it. Join the result: a
   * failure here would otherwise look like a command that never ends.
   */
  CompletableFuture<UUID> when(UUID project, TaskState state, Consumer<UUID> work) {
    return CompletableFuture.supplyAsync(() -> {
      long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
      while (System.nanoTime() < deadline) {
        List<TaskInfo> found =
            tasks
                .list(TaskQuery.firstPage().withProject(project).withStates(EnumSet.of(state)))
                .items();
        if (!found.isEmpty()) {
          UUID task = found.getFirst().id();
          work.accept(task);
          return task;
        }
        pause();
      }
      throw new IllegalStateException("No task of the project reached " + state);
    });
  }

  /** From wherever the task is to a plan waiting for approval. */
  void plan(UUID task, PlanDraft plan) {
    if (tasks.get(task).state() == TaskState.CREATED) {
      workflow.advance(task, TaskState.ANALYZING, "analysing");
    }
    if (tasks.get(task).state() == TaskState.ANALYZING) {
      workflow.advance(task, TaskState.PLANNING, "planning");
    }
    workflow.submitPlan(task, plan);
  }

  static PlanDraft oneStep(String summary) {
    return new PlanDraft(
        summary,
        List.of(new PlanDraft.Step("Add the endpoint", "Return 200", List.of("Health.java"))),
        List.of("Clients may cache the answer"),
        List.of("GET /health answers 200"));
  }

  static UUID project(CoreAccess core, Path repository) {
    return core.service(ProjectService.class).create(null, repository.toString()).id();
  }

  static void pause() {
    try {
      Thread.sleep(20);
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }
}
