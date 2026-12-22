package io.github.brunocorreiadev.docgen.backend.executions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow.CorrectionAnswer;
import io.github.brunocorreiadev.docgen.backend.executions.NextMove.Kind;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Steps an execution gains after the last one of its plan, moved by hand (D-49). */
class CorrectionTest {

  @TempDir Path temp;

  private Path root;
  private BackendContext backend;
  private TaskService tasks;
  private TaskWorkflow taskWorkflow;
  private ExecutionService executions;
  private ExecutionWorkflow workflow;
  private ProjectInfo project;

  @BeforeEach
  void start() throws IOException {
    root = Files.createDirectories(temp.resolve("repo")).toRealPath();
    Files.writeString(root.resolve("a.txt"), "a\n");
    Files.writeString(root.resolve("README.md"), "# App\n");
    backend = BackendContext.start(temp.resolve("data"));
    tasks = backend.bean(TaskService.class);
    taskWorkflow = backend.bean(TaskWorkflow.class);
    executions = backend.bean(ExecutionService.class);
    workflow = backend.bean(ExecutionWorkflow.class);
    ProjectService projects = backend.bean(ProjectService.class);
    project = projects.create("app", root.toString());
    project = projects.setRepositoryWriteAllowed(project.id(), true);
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  @Test
  void anAcceptedCorrectionIsOneMoreStepWithTheRulesOfTheOthers() throws IOException {
    UUID task = validating();
    workflow.proposeCorrection(
        task, "correction: a verification failed", correction(CorrectionSource.VERIFICATION));

    TaskInfo waiting = tasks.get(task);
    assertThat(waiting.state()).isEqualTo(TaskState.WAITING_APPROVAL);
    assertThat(waiting.progress().totalSteps()).as("nothing was added yet").isOne();
    assertThat(tasks.transitions(task).getLast().reason())
        .isEqualTo("Operation 2: correct what made a verification fail: Use c");
    OperationInfo asked = executions.operation(task, 2);
    assertThat(asked.kind()).isEqualTo(OperationKind.CORRECTION);
    assertThat(asked.correction()).isEqualTo(correction(CorrectionSource.VERIFICATION));

    tasks.approve(task, ApprovalKind.OPERATION, 2);
    // Corrected by hand while the question was open: it must not block a later resume.
    Files.writeString(root.resolve("a.txt"), "by hand\n");
    assertThat(workflow.settleCorrection(task)).isEqualTo(CorrectionAnswer.ACCEPTED);

    assertThat(executions.operation(task, 2).status()).isEqualTo(OperationStatus.DONE);
    assertThat(tasks.get(task).progress()).isEqualTo(new TaskInfo.Progress(1, 2, null));
    StepInfo added = executions.list(task).getLast().steps().getLast();
    assertThat(added.origin()).isEqualTo(StepOrigin.CORRECTION);
    assertThat(added.index()).isEqualTo(2);
    assertThat(added.description()).isEqualTo("Write c instead of b");
    assertThat(added.files()).containsExactly("a.txt");
    assertThat(workflow.settleCorrection(task)).as("once").isEqualTo(CorrectionAnswer.NONE);
    assertThat(workflow.verifying(task)).as("to be verified again").isFalse();

    taskWorkflow.fail(task, "TEST", "stopped", true, Actor.SYSTEM);
    assertThat(tasks.resume(task).state()).isEqualTo(TaskState.EXECUTING);
    workflow.startStep(task, 2);
    assertThat(workflow.next(task, 2)).isEqualTo(new NextMove(Kind.WORK, 0));
    done(task, 2, 3, "by hand", "c");
    workflow.finishStep(task, 2);
    assertThat(root.resolve("a.txt")).hasContent("c\n");
    assertThat(tasks.get(task).progress().completedSteps()).isEqualTo(2);
    assertThat(workflow.nextVerification(task, List.of()).kind()).isEqualTo(Kind.FINISH);
  }

  @Test
  void aRefusedCorrectionSaysWhatItWasAbout() {
    for (CorrectionSource source : CorrectionSource.values()) {
      UUID task = validating();
      if (source == CorrectionSource.REVIEW) {
        taskWorkflow.advance(task, TaskState.REVIEWING, null);
      }
      workflow.proposeCorrection(task, "correction", correction(source));
      tasks.reject(task, ApprovalKind.OPERATION, 2, "No");

      assertThat(workflow.settleCorrection(task))
          .isEqualTo(
              source == CorrectionSource.REVIEW
                  ? CorrectionAnswer.REFUSED_AFTER_REVIEW
                  : CorrectionAnswer.REFUSED_AFTER_VERIFICATION);
      assertThat(executions.list(task).getLast().steps()).hasSize(1);
      restore();
    }
  }

  @Test
  void aCorrectionFromAModelIsCheckedBeforeTheTaskMoves() {
    UUID task = validating();
    assertThatThrownBy(() ->
            workflow.proposeCorrection(
                task,
                "correction",
                new CorrectionInfo(
                    CorrectionSource.VERIFICATION, "c", "t", "d", List.of("../outside"))))
        .isInstanceOfSatisfying(
            TaskException.class,
            e -> assertThat(e.reason()).isEqualTo(TaskException.Reason.INVALID_INPUT));

    assertThat(tasks.get(task).state()).isEqualTo(TaskState.VALIDATING);
    assertThat(taskWorkflow.correctionsLeft(task)).isEqualTo(3);
  }

  @Test
  void anAnswerNobodyActedOnIsAskedAgainAfterAResume() {
    UUID task = validating();
    workflow.proposeCorrection(task, "correction", correction(CorrectionSource.VERIFICATION));
    tasks.approve(task, ApprovalKind.OPERATION, 2);
    taskWorkflow.fail(task, "TEST", "stopped", true, Actor.SYSTEM);
    tasks.resume(task);

    assertThat(executions.operation(task, 2).status()).isEqualTo(OperationStatus.WITHDRAWN);
    assertThat(workflow.settleCorrection(task)).isEqualTo(CorrectionAnswer.NONE);
  }

  @Test
  void documentationRejectedOnceIsWrittenAgainAndRejectedTwiceIsLeftOut() {
    UUID task = executed();
    workflow.addDocumentationStep(task, "Update the documentation", "Do it", List.of());
    workflow.startStep(task, 2);
    propose(task, 2, "README.md", "# App", "# The app");
    workflow.ask(task, 2);
    tasks.reject(task, ApprovalKind.OPERATION, 2, "Shorter");
    assertThat(workflow.next(task, 2)).isEqualTo(new NextMove(Kind.WORK, 0));

    propose(task, 2, "README.md", "# App", "# An app");
    workflow.ask(task, 3);
    tasks.reject(task, ApprovalKind.OPERATION, 3, "No");
    assertThat(workflow.next(task, 2)).isEqualTo(new NextMove(Kind.FINISH, 0));
  }

  @Test
  void aStepThatOnlyHelpsCanBeSkipped() {
    UUID task = executed();
    workflow.addDocumentationStep(task, "Update the documentation", "Do it", List.of());
    workflow.startStep(task, 2);
    workflow.skipStep(task, 2, "the model did not answer");

    ExecutionInfo execution = executions.list(task).getLast();
    assertThat(execution.steps().getLast().state()).isEqualTo(StepState.SKIPPED);
    assertThat(tasks.get(task).progress().completedSteps()).isEqualTo(2);
    assertThat(executions.log(execution.id(), 0, 100))
        .extracting(LogEntry::message)
        .last()
        .isEqualTo("Step 2 was skipped: the model did not answer");
  }

  @Test
  void aStepIsNotAddedWhileOneIsLeft() {
    UUID task = approved();
    executions.start(task);
    assertThatThrownBy(() -> workflow.addDocumentationStep(task, "t", "d", List.of()))
        .isInstanceOf(TaskException.class);
    assertThat(executions.list(task).getLast().steps()).hasSize(1);
  }

  private static CorrectionInfo correction(CorrectionSource source) {
    return new CorrectionInfo(
        source, "b is not accepted", "Use c", "Write c instead of b", List.of("a.txt"));
  }

  /** A task whose only step is done and whose verifications are over. */
  private UUID validating() {
    UUID task = executed();
    workflow.nextVerification(task, List.of());
    taskWorkflow.advance(task, TaskState.VALIDATING, null);
    return task;
  }

  private UUID executed() {
    UUID task = approved();
    executions.start(task);
    workflow.startStep(task, 1);
    done(task, 1, 1, "a", "b");
    workflow.finishStep(task, 1);
    return task;
  }

  private UUID approved() {
    UUID task = tasks.create(project.id(), "Do it").id();
    taskWorkflow.advance(task, TaskState.ANALYZING, null);
    taskWorkflow.advance(task, TaskState.PLANNING, null);
    taskWorkflow.submitPlan(
        task,
        new PlanDraft(
            "The plan",
            List.of(new PlanDraft.Step("Step 1", "Change a.txt", List.of("a.txt"))),
            List.of(),
            List.of()));
    tasks.approve(task, ApprovalKind.PLAN, 1);
    return task;
  }

  private void done(UUID task, int step, int number, String find, String replace) {
    propose(task, step, "a.txt", find, replace);
    workflow.ask(task, number);
    tasks.approve(task, ApprovalKind.OPERATION, number);
    backend.bean(ChangeSetRunner.class).run(project, task, number);
  }

  private void propose(UUID task, int step, String path, String find, String replace) {
    ChangeDraft draft =
        new ChangeDraft(
            "s",
            List.of(
                new ChangeDraft.File(
                    ChangeAction.MODIFY,
                    path,
                    null,
                    List.of(new ChangeDraft.Edit(find, replace)))));
    workflow.propose(
        task, step, backend.bean(ChangePreparer.class).prepare(project, List.of(path), draft));
  }

  private void restore() {
    try {
      Files.writeString(root.resolve("a.txt"), "a\n");
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }
}
