package io.github.brunocorreiadev.docgen.backend.tasks;

import static io.github.brunocorreiadev.docgen.backend.tasks.TaskServiceTest.plan;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskServiceTest.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Recovery of interrupted tasks (D-42): a task survives a restart, comes back as a recoverable
 * failure, and resumes from its last checkpoint only if the files it touched are as it left them.
 * Each test runs on its own data folder, because recovery looks at every task in the database.
 */
class TaskRecoveryTest {

  @TempDir Path temp;

  @Test
  void aTaskRunningWhenDocGenStopsComesBackAsARecoverableFailure() throws IOException {
    Path data = temp.resolve("data");
    Path repository = Files.createDirectories(temp.resolve("repo"));
    UUID running;
    UUID waiting;
    UUID created;
    try (BackendContext backend = BackendContext.start(data)) {
      UUID project = project(backend, repository);
      TaskService tasks = backend.bean(TaskService.class);
      TaskWorkflow workflow = backend.bean(TaskWorkflow.class);
      running = executing(tasks, workflow, project);
      Files.writeString(repository.resolve("Health.java"), "class Health {}");
      workflow.checkpoint(
          running,
          new CheckpointDraft(
              "step-1",
              1,
              Map.of("tests", "passed"),
              Map.of("Health.java", AuthorizedWriter.sha256("class Health {}"))));
      waiting = tasks.create(project, "waiting").id();
      workflow.advance(waiting, TaskState.ANALYZING, null);
      workflow.advance(waiting, TaskState.PLANNING, null);
      workflow.submitPlan(waiting, plan());
      created = tasks.create(project, "not started").id();
      // The context closes here with the task still EXECUTING, as after a crash: nothing on the
      // way down touches tasks, so a clean stop and a crash leave the same rows.
    }

    try (BackendContext backend = BackendContext.start(data)) {
      TaskService tasks = backend.bean(TaskService.class);

      TaskInfo interrupted = tasks.get(running);
      assertThat(interrupted.state()).isEqualTo(TaskState.FAILED);
      assertThat(interrupted.failure().code()).isEqualTo(TaskWorkflow.INTERRUPTED);
      assertThat(interrupted.failure().recoverable()).isTrue();
      assertThat(interrupted.failure().message()).contains("EXECUTING");
      assertThat(tasks.transitions(running).getLast())
          .satisfies(t -> {
            assertThat(t.from()).isEqualTo(TaskState.EXECUTING);
            assertThat(t.actor()).isEqualTo(Actor.SYSTEM);
          });
      assertThat(backend.bean(AuditService.class).forTask(running))
          .extracting(AuditEventInfo::action)
          .endsWith("TASK_FAILED");
      // A task waiting for the user goes on waiting. One nobody started would wait for ever,
      // because the process that was going to start it is gone (D-47).
      assertThat(tasks.get(waiting).state()).isEqualTo(TaskState.WAITING_APPROVAL);
      assertThat(tasks.get(waiting).pendingApproval()).isNotNull();
      assertThat(tasks.get(created).state()).isEqualTo(TaskState.FAILED);
      assertThat(tasks.get(created).failure().code()).isEqualTo(TaskWorkflow.INTERRUPTED);
      assertThat(tasks.resume(created).state()).isEqualTo(TaskState.CREATED);

      TaskInfo resumed = tasks.resume(running);

      assertThat(resumed.state()).isEqualTo(TaskState.EXECUTING);
      assertThat(resumed.failure()).isNull();
      assertThat(resumed.progress()).isEqualTo(new TaskInfo.Progress(1, 2, null));
      assertThat(tasks.transitions(running).getLast())
          .satisfies(t -> {
            assertThat(t.from()).isEqualTo(TaskState.FAILED);
            assertThat(t.to()).isEqualTo(TaskState.EXECUTING);
            assertThat(t.actor()).isEqualTo(Actor.USER);
          });
      assertThat(backend.bean(AuditService.class).forTask(running))
          .last()
          .satisfies(event -> {
            assertThat(event.action()).isEqualTo("TASK_RESUMED");
            assertThat(event.detail()).containsEntry("checkpoint", 1);
          });
    }
  }

  @Test
  void aFileChangedSinceTheCheckpointBlocksTheResumeUntilItIsBack() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo"));
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      TaskService tasks = backend.bean(TaskService.class);
      TaskWorkflow workflow = backend.bean(TaskWorkflow.class);
      UUID task = executing(tasks, workflow, project(backend, repository));
      Files.createDirectories(repository.resolve("src"));
      Files.writeString(repository.resolve("src/App.java"), "v1");
      Map<String, String> touched = new HashMap<>();
      touched.put("src/App.java", AuthorizedWriter.sha256("v1"));
      touched.put("src/Old.java", null);
      workflow.checkpoint(task, new CheckpointDraft("step-1", 1, null, touched));
      // A later step changed the same file again: the last hash is the one that counts.
      Files.writeString(repository.resolve("src/App.java"), "v2");
      workflow.checkpoint(
          task,
          new CheckpointDraft(
              "step-2", 2, null, Map.of("src/App.java", AuthorizedWriter.sha256("v2"))));
      workflow.fail(task, TaskWorkflow.INTERRUPTED, "stopped", true, Actor.SYSTEM);

      Files.writeString(repository.resolve("src/App.java"), "edited by hand");
      Files.writeString(repository.resolve("src/Old.java"), "brought back");

      assertThatThrownBy(() -> tasks.resume(task))
          .isInstanceOfSatisfying(
              TaskException.class,
              e -> {
                assertThat(e.reason()).isEqualTo(Reason.RESUME_CONFLICT);
                assertThat(e.paths()).containsExactlyInAnyOrder("src/App.java", "src/Old.java");
              });
      assertThat(tasks.get(task).state()).isEqualTo(TaskState.FAILED);

      Files.writeString(repository.resolve("src/App.java"), "v2");
      Files.delete(repository.resolve("src/Old.java"));
      assertThat(tasks.resume(task).progress().completedSteps()).isEqualTo(2);
    }
  }

  @Test
  void aTaskWithoutACheckpointStartsOverAndOneWithoutItsRepositoryWaits() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo"));
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      TaskService tasks = backend.bean(TaskService.class);
      TaskWorkflow workflow = backend.bean(TaskWorkflow.class);
      UUID project = project(backend, repository);

      UUID early = tasks.create(project, "early").id();
      workflow.advance(early, TaskState.ANALYZING, null);
      workflow.fail(early, TaskWorkflow.INTERRUPTED, "stopped", true, Actor.SYSTEM);
      TaskInfo restarted = tasks.resume(early);
      assertThat(restarted.state()).isEqualTo(TaskState.CREATED);
      assertThat(restarted.progress().completedSteps()).isZero();

      UUID late = executing(tasks, workflow, project);
      Files.writeString(repository.resolve("a.txt"), "a");
      workflow.checkpoint(
          late, new CheckpointDraft("s", 1, null, Map.of("a.txt", AuthorizedWriter.sha256("a"))));
      workflow.fail(late, TaskWorkflow.INTERRUPTED, "stopped", true, Actor.SYSTEM);
      Path moved = temp.resolve("moved");
      Files.move(repository, moved);
      refused(() -> tasks.resume(late), Reason.REPOSITORY_UNAVAILABLE);
      Files.move(moved, repository);
      assertThat(tasks.resume(late).state()).isEqualTo(TaskState.EXECUTING);

      refused(() -> tasks.resume(late), Reason.INVALID_STATE);
    }
  }

  private static UUID project(BackendContext backend, Path repository) {
    return backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  private static UUID executing(TaskService tasks, TaskWorkflow workflow, UUID project) {
    UUID task = tasks.create(project, "Add a health endpoint").id();
    workflow.advance(task, TaskState.ANALYZING, null);
    workflow.advance(task, TaskState.PLANNING, null);
    workflow.submitPlan(task, plan("Health.java"));
    tasks.approve(task, ApprovalKind.PLAN, 1);
    workflow.advance(task, TaskState.EXECUTING, null);
    return task;
  }
}
