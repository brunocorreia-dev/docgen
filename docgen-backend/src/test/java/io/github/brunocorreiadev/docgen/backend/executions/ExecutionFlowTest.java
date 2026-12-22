package io.github.brunocorreiadev.docgen.backend.executions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandFixture;
import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventRecord;
import io.github.brunocorreiadev.docgen.backend.executions.NextMove.Kind;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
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
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * The records of an execution, moved by hand as the Orchestrator does: proposals, decisions,
 * writes, and what a resume, a new plan or a cancellation finds (D-48).
 */
class ExecutionFlowTest {

  @TempDir Path temp;

  private Path root;
  private BackendContext backend;
  private TaskService tasks;
  private TaskWorkflow taskWorkflow;
  private ExecutionService executions;
  private ExecutionWorkflow workflow;
  private ChangeSetRunner runner;
  private CommandRunner commandRunner;
  private ChangePreparer preparer;
  private ProjectInfo project;

  @BeforeEach
  void start() throws IOException {
    root = Files.createDirectories(temp.resolve("repo")).toRealPath();
    write("a.txt", "a\n");
    write("old.txt", "old\n");
    open();
    ProjectService projects = backend.bean(ProjectService.class);
    project = projects.create("app", root.toString());
    project = projects.setRepositoryWriteAllowed(project.id(), true);
  }

  private void open() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    tasks = backend.bean(TaskService.class);
    taskWorkflow = backend.bean(TaskWorkflow.class);
    executions = backend.bean(ExecutionService.class);
    workflow = backend.bean(ExecutionWorkflow.class);
    runner = backend.bean(ChangeSetRunner.class);
    commandRunner = backend.bean(CommandRunner.class);
    preparer = backend.bean(ChangePreparer.class);
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  @Test
  void anExecutionStartsOnlyFromAnApprovedPlanInAProjectThatAllowsWrites() {
    UUID task = approved(1);
    ProjectService projects = backend.bean(ProjectService.class);
    projects.setRepositoryWriteAllowed(project.id(), false);
    assertThatThrownBy(() -> executions.start(task))
        .isInstanceOfSatisfying(
            ExecutionException.class,
            e -> assertThat(e.reason()).isEqualTo(ExecutionException.Reason.WRITE_NOT_ALLOWED));
    assertThat(tasks.get(task).state()).as("nothing started").isEqualTo(TaskState.APPROVED);
    assertThat(executions.list(task)).isEmpty();
    assertThatThrownBy(() -> taskWorkflow.advance(task, TaskState.EXECUTING, "by itself"))
        .as("approving a plan does not execute it, and an agent cannot either")
        .isInstanceOf(TaskException.class);

    projects.setRepositoryWriteAllowed(project.id(), true);
    ExecutionInfo execution = executions.start(task);
    assertThat(execution.number()).isOne();
    assertThat(execution.state()).isEqualTo(ExecutionState.RUNNING);
    assertThat(execution.steps()).extracting(StepInfo::state).containsExactly(StepState.PENDING);
    assertThatThrownBy(() -> executions.start(task)).isInstanceOf(TaskException.class);
  }

  @Test
  void changesAndDeletionsAreTwoQuestionsAndTheStepEndsAfterBoth() throws IOException {
    UUID task = executing(1);
    workflow.startStep(task, 1);
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.WORK, 0));

    propose(task, 1, modify("a.txt", "a", "b"), delete("old.txt"));

    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.ASK, 1));
    workflow.ask(task, 1);
    TaskInfo waiting = tasks.get(task);
    assertThat(waiting.state()).isEqualTo(TaskState.WAITING_APPROVAL);
    assertThat(waiting.pendingApproval().version()).isEqualTo(1);
    assertThat(tasks.transitions(task).getLast().reason())
        .isEqualTo("Operation 1: modify 1 file: a.txt");
    assertThat(executions.changes(task, 1).getFirst().after()).isEqualTo("b\n");
    assertThat(root.resolve("a.txt")).hasContent("a\n");

    tasks.approve(task, ApprovalKind.OPERATION, 1);
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.CARRY_OUT, 1));
    runner.run(project, task, 1);
    assertThat(root.resolve("a.txt")).hasContent("b\n");
    assertThat(root.resolve("old.txt")).exists();

    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.ASK, 2));
    workflow.ask(task, 2);
    tasks.reject(task, ApprovalKind.OPERATION, 2, "Keep it");
    // A rejected deletion is left out; the step is over all the same.
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.FINISH, 0));
    workflow.startStep(task, 1);
    workflow.finishStep(task, 1);

    assertThat(root.resolve("old.txt")).exists();
    assertThat(tasks.get(task).progress().completedSteps()).isEqualTo(1);
    assertThat(executions.operations(task))
        .extracting(OperationInfo::kind, OperationInfo::status, OperationInfo::comment)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                OperationKind.CHANGE_SET, OperationStatus.DONE, null),
            org.assertj.core.groups.Tuple.tuple(
                OperationKind.DELETION, OperationStatus.REJECTED, "Keep it"));
    UUID execution = executions.list(task).getFirst().id();
    assertThat(events(task))
        .filteredOn(event -> event.type().startsWith("task.step"))
        .extracting(EventRecord::type)
        .containsExactly("task.step_started", "task.step_completed");
    assertThat(events(task))
        .filteredOn(event -> event.type().equals("execution.log"))
        .hasSameSizeAs(executions.log(execution, 0, 100))
        .allMatch(event -> execution.equals(event.executionId()));
  }

  @Test
  void rejectedOrOutdatedChangesAreProposedAgainAndTakeTheirDeletionWithThem() throws IOException {
    UUID task = executing(1);
    workflow.startStep(task, 1);
    propose(task, 1, modify("a.txt", "a", "b"), delete("old.txt"));
    workflow.ask(task, 1);
    tasks.reject(task, ApprovalKind.OPERATION, 1, "Call it c");
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.WORK, 0));

    propose(task, 1, modify("a.txt", "a", "c"));
    workflow.ask(task, 3);
    tasks.approve(task, ApprovalKind.OPERATION, 3);
    write("a.txt", "mine\n");
    runner.run(project, task, 3);

    assertThat(root.resolve("a.txt")).hasContent("mine\n");
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.WORK, 0));
    assertThat(executions.operations(task))
        .extracting(OperationInfo::status)
        .containsExactly(
            OperationStatus.REJECTED, OperationStatus.WITHDRAWN, OperationStatus.OUTDATED);
    assertThat(executions.operation(task, 3).comment()).contains("a.txt");
  }

  @Test
  void aStepWithNothingToChangeIsFinished() {
    UUID task = executing(1);
    workflow.startStep(task, 1);
    propose(task, 1);
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.FINISH, 0));
    assertThat(executions.operations(task)).isEmpty();
  }

  @Test
  void aCrashInTheMiddleOfAWriteIsNoConflictAndTheResumeFinishesIt() throws IOException {
    UUID task = executing(2);
    workflow.startStep(task, 1);
    done(task, 1, modify("a.txt", "a", "b"));
    workflow.finishStep(task, 1);
    workflow.startStep(task, 2);
    propose(task, 2, modify("a.txt", "b", "c"), create("new.txt", "n"));
    workflow.ask(task, 2);
    tasks.approve(task, ApprovalKind.OPERATION, 2);
    workflow.begin(task, 2, path -> Optional.empty());
    write("a.txt", "c\n"); // written, and then the power went out

    backend.close();
    open();
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.FAILED);
    assertThat(executions.list(task).getFirst().state()).isEqualTo(ExecutionState.FAILED);

    assertThat(tasks.resume(task).state()).isEqualTo(TaskState.EXECUTING);
    assertThat(executions.list(task).getFirst().state()).isEqualTo(ExecutionState.RUNNING);
    workflow.startStep(task, 2);
    assertThat(workflow.next(task, 2)).isEqualTo(new NextMove(Kind.CARRY_OUT, 2));
    runner.run(project, task, 2);
    assertThat(root.resolve("a.txt")).hasContent("c\n");
    assertThat(root.resolve("new.txt")).hasContent("n");
  }

  @Test
  void afterAConflictTheTaskIsPlannedAgainFromWhatIsOnDisk() throws IOException {
    UUID task = executing(2);
    workflow.startStep(task, 1);
    done(task, 1, modify("a.txt", "a", "b"));
    workflow.finishStep(task, 1);
    workflow.startStep(task, 2);
    propose(task, 2, delete("old.txt"));
    workflow.ask(task, 2);
    tasks.approve(task, ApprovalKind.OPERATION, 2);
    taskWorkflow.fail(task, "TEST", "stopped", true, Actor.SYSTEM);
    write("a.txt", "mine\n");
    assertThatThrownBy(() -> tasks.resume(task))
        .isInstanceOfSatisfying(
            TaskException.class, e -> assertThat(e.paths()).containsExactly("a.txt"));

    assertThat(tasks.replan(task).state()).isEqualTo(TaskState.PLANNING);

    assertThat(executions.operation(task, 2).status()).isEqualTo(OperationStatus.WITHDRAWN);
    // The new starting point: a failure while planning can be resumed without the old conflict.
    taskWorkflow.fail(task, "TEST", "stopped", true, Actor.SYSTEM);
    assertThat(tasks.resume(task).state()).isEqualTo(TaskState.PLANNING);
    taskWorkflow.submitPlan(task, plan(1));
    tasks.approve(task, ApprovalKind.PLAN, 2);
    assertThat(executions.start(task).number()).isEqualTo(2);
    assertThat(executions.list(task))
        .extracting(ExecutionInfo::state)
        .containsExactly(ExecutionState.FAILED, ExecutionState.RUNNING);
    workflow.startStep(task, 1);
    propose(task, 1, delete("old.txt"));
    assertThat(workflow.next(task, 1)).as("numbers go on").isEqualTo(new NextMove(Kind.ASK, 3));
  }

  @Test
  void withEveryStepDoneAFileTheUserFixedIsNoConflict() throws IOException {
    UUID task = executing(1);
    workflow.startStep(task, 1);
    done(task, 1, modify("a.txt", "a", "b"));
    workflow.finishStep(task, 1);
    taskWorkflow.advance(task, TaskState.VALIDATING, null);
    taskWorkflow.fail(task, "VALIDATION_FAILED", "tests failed", true, Actor.SYSTEM);
    write("a.txt", "fixed by hand\n");

    assertThat(tasks.resume(task).state()).isEqualTo(TaskState.EXECUTING);
  }

  @Test
  void aCancellationClosesTheExecutionAndStillRecordsTheWriteInProgress() {
    UUID task = executing(1);
    workflow.startStep(task, 1);
    propose(task, 1, modify("a.txt", "a", "b"), delete("old.txt"));
    workflow.ask(task, 1);
    tasks.approve(task, ApprovalKind.OPERATION, 1);
    workflow.begin(task, 1, path -> Optional.empty());
    tasks.cancel(task);
    workflow.applied(task, 1); // the writer was past the point of stopping

    ExecutionInfo execution = executions.list(task).getFirst();
    assertThat(execution.state()).isEqualTo(ExecutionState.CANCELLED);
    assertThat(execution.steps().getFirst().state()).isEqualTo(StepState.SKIPPED);
    assertThat(executions.operations(task))
        .extracting(OperationInfo::status)
        .containsExactly(OperationStatus.DONE, OperationStatus.WITHDRAWN);
    assertThatThrownBy(() -> workflow.startStep(task, 1)).isInstanceOf(TaskException.class);
  }

  /** The user must not read that nothing changed while a file of the change set is still there. */
  @Test
  void aRollbackThatIsNotCompleteIsRecordedAndTheResumeFinishesTheWrite() throws IOException {
    UUID task = approvedTwoFiles();
    AuthorizedWriter failing = failing();
    ChangeSetRunner broken = new ChangeSetRunner(workflow, new ChangeApplier(failing));

    assertThatThrownBy(() -> broken.run(project, task, 1))
        .isInstanceOfSatisfying(
            RollbackIncompleteException.class, e -> assertThat(e.files()).containsExactly("a.txt"));

    assertThat(root.resolve("a.txt")).as("still changed").hasContent("A\n");
    OperationInfo open = executions.operation(task, 1);
    assertThat(open.status()).as("not over").isEqualTo(OperationStatus.RUNNING);
    assertThat(open.comment()).contains("a.txt").doesNotContain("old.txt");
    assertThat(log(task)).last().asString().contains("a.txt").doesNotContain("Nothing was written");

    taskWorkflow.fail(task, "ROLLBACK_INCOMPLETE", "a.txt", true, Actor.SYSTEM);
    tasks.resume(task);
    workflow.startStep(task, 1);
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.CARRY_OUT, 1));
    runner.run(project, task, 1);
    assertThat(root.resolve("old.txt")).hasContent("OLD\n");
    assertThat(executions.operation(task, 1).status()).isEqualTo(OperationStatus.DONE);
    assertThat(executions.operation(task, 1).comment()).as("solved").isNull();
  }

  @Test
  void aCancelledOrReplannedTaskKeepsTheListOfFilesThatStayedChanged() throws IOException {
    UUID cancelled = approvedTwoFiles();
    AuthorizedWriter failing = failing();
    ChangeSetRunner broken = new ChangeSetRunner(workflow, new ChangeApplier(failing));
    doAnswer(
            call -> {
              tasks.cancel(cancelled); // The user gives up while the files are being written.
              throw new UncheckedIOException(new IOException("No space left on device"));
            })
        .when(failing)
        .writeChange(any(), any(), eq("old.txt"), any(), any(), any(), anyBoolean());
    assertThatThrownBy(() -> broken.run(project, cancelled, 1))
        .isInstanceOf(RollbackIncompleteException.class);
    assertThat(executions.operation(cancelled, 1).status()).isEqualTo(OperationStatus.FAILED);
    assertThat(executions.operation(cancelled, 1).comment()).contains("a.txt");

    write("a.txt", "a\n");
    UUID replanned = approvedTwoFiles();
    ChangeSetRunner again = new ChangeSetRunner(workflow, new ChangeApplier(failing()));
    assertThatThrownBy(() -> again.run(project, replanned, 1))
        .isInstanceOf(RollbackIncompleteException.class);
    taskWorkflow.fail(replanned, "ROLLBACK_INCOMPLETE", "a.txt", true, Actor.SYSTEM);
    tasks.replan(replanned);
    assertThat(executions.operation(replanned, 1).status()).isEqualTo(OperationStatus.FAILED);
    assertThat(executions.operation(replanned, 1).comment()).contains("a.txt");
  }

  /** After a crash DocGen may have written already: "nothing was written" would be a guess. */
  @Test
  void aConflictFoundByAResumeDoesNotSayThatNothingWasWritten() throws IOException {
    UUID task = approvedTwoFiles();
    workflow.begin(task, 1, path -> Optional.empty());
    write("a.txt", "A\n");
    backend.close();
    open();
    write("old.txt", "mine\n");
    tasks.resume(task);
    workflow.startStep(task, 1);

    runner.run(project, task, 1);

    assertThat(root.resolve("a.txt")).as("put back").hasContent("a\n");
    assertThat(executions.operation(task, 1).status()).isEqualTo(OperationStatus.OUTDATED);
    assertThat(log(task))
        .noneMatch(line -> line.contains("Nothing was written"))
        .anyMatch(line -> line.contains("put back") && line.contains("old.txt"));
  }

  /** The permissions of a deleted file are gone with it: a crash must not lose them. */
  @Test
  void aFileDeletedBeforeACrashComesBackWithItsPermissions() throws IOException {
    assumeThat(Files.getFileStore(root).supportsFileAttributeView("posix")).isTrue();
    write("run.sh", "#!/bin/sh\n");
    Set<PosixFilePermission> executable = PosixFilePermissions.fromString("rwxr-x--x");
    Files.setPosixFilePermissions(root.resolve("run.sh"), executable);
    UUID task = executing(1);
    workflow.startStep(task, 1);
    propose(task, 1, delete("run.sh"), delete("old.txt"));
    workflow.ask(task, 1);
    tasks.approve(task, ApprovalKind.OPERATION, 1);
    crashAfterDeleting(task, "run.sh");
    // A second interruption finds the file gone: what was recorded before must stay.
    tasks.resume(task);
    workflow.startStep(task, 1);
    crashAfterDeleting(task, null);

    write("old.txt", "mine\n"); // Somebody else's change: the whole set is undone.
    tasks.resume(task);
    workflow.startStep(task, 1);
    runner.run(project, task, 1);

    assertThat(root.resolve("run.sh")).hasContent("#!/bin/sh\n");
    assertThat(Files.getPosixFilePermissions(root.resolve("run.sh"))).isEqualTo(executable);
    assertThat(root.resolve("old.txt")).hasContent("mine\n");
  }

  /** The runner's own path up to the first deletion, and then the power goes out. */
  private void crashAfterDeleting(UUID task, String path) throws IOException {
    AuthorizedWriter dying = spy(backend.bean(AuthorizedWriter.class));
    doAnswer(
            call -> {
              if (path != null) {
                Files.delete(root.resolve(path));
              }
              throw new OutOfMemoryError("stands for the end of the process");
            })
        .when(dying)
        .deleteFromRepository(any(), any(), any(), any(), anyBoolean());
    assertThatThrownBy(
            () -> new ChangeSetRunner(workflow, new ChangeApplier(dying)).run(project, task, 1))
        .isInstanceOf(OutOfMemoryError.class);
    backend.close();
    open();
  }

  /** Operation 1 changes a.txt and old.txt, and the user approved it. */
  private UUID approvedTwoFiles() {
    UUID task = executing(1);
    workflow.startStep(task, 1);
    propose(task, 1, modify("a.txt", "a", "A"), modify("old.txt", "old", "OLD"));
    workflow.ask(task, 1);
    tasks.approve(task, ApprovalKind.OPERATION, 1);
    return task;
  }

  /** The real writer on a disk that gets full at old.txt, and then refuses to restore a.txt. */
  private AuthorizedWriter failing() {
    AuthorizedWriter writer = spy(backend.bean(AuthorizedWriter.class));
    UncheckedIOException full =
        new UncheckedIOException(new IOException("No space left on device"));
    doThrow(full)
        .when(writer)
        .writeChange(any(), any(), eq("old.txt"), any(), any(), any(), anyBoolean());
    doThrow(full)
        .when(writer)
        .writeChange(any(), any(), eq("a.txt"), eq("a\n"), any(), any(), anyBoolean());
    return writer;
  }

  private List<String> log(UUID task) {
    return executions.log(executions.list(task).getLast().id(), 0, 500).stream()
        .map(LogEntry::message)
        .toList();
  }

  @Test
  void aCommandAsksRunsAndKeepsItsResult() {
    CommandInfo hello = declare("hello", false, "print", "hi");
    UUID task = executing(1);
    workflow.startStep(task, 1);
    int number = workflow.proposeCommand(task, 1, hello);
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.ASK, number));
    workflow.ask(task, number);
    assertThat(tasks.transitions(task).getLast().reason())
        .startsWith("Operation 1: run hello: ")
        .contains("print hi");
    tasks.approve(task, ApprovalKind.OPERATION, number);
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.CARRY_OUT, number));

    assertThat(commandRunner.run(project, task, number, stop -> {}))
        .hasValueSatisfying(result -> assertThat(result.succeeded()).isTrue());

    // The step is not answered: the Executor still has to say what it does with the result.
    assertThat(workflow.next(task, 1)).isEqualTo(new NextMove(Kind.WORK, 0));
    OperationInfo done = executions.operation(task, number);
    assertThat(done.status()).isEqualTo(OperationStatus.DONE);
    assertThat(done.command().output()).startsWith("hi").contains(root.toString());
    assertThat(done.command().succeeded()).isTrue();
    assertThat(backend.bean(AuditService.class).forTask(task))
        .extracting(AuditEventInfo::action)
        .contains("COMMAND_STARTED", "COMMAND_FINISHED");
  }

  @Test
  void anApprovalIsVoidWhenTheDeclarationChangedOrCommandsWereTurnedOff() {
    CommandInfo first = declare("build", true, "print", "one");
    UUID task = executing(1);
    workflow.startStep(task, 1);
    int preapproved = workflow.proposeCommand(task, 1, first);
    assertThat(workflow.next(task, 1))
        .as("no question for a pre-approved command")
        .isEqualTo(new NextMove(Kind.CARRY_OUT, preapproved));
    CommandInfo second = declare("build", true, "print", "two");
    assertThat(commandRunner.run(project, task, preapproved, stop -> {})).isEmpty();

    int again = workflow.proposeCommand(task, 1, second);
    backend.bean(CommandService.class).setEnabled(project.id(), false);
    assertThat(commandRunner.run(project, task, again, stop -> {})).isEmpty();
    assertThat(executions.operations(task))
        .extracting(OperationInfo::status)
        .containsOnly(OperationStatus.OUTDATED);
  }

  @Test
  void anInterruptedCommandIsNotRunAgainByItself() throws IOException {
    CommandInfo build = declare("build", true, "print", "x");
    UUID task = executing(1);
    workflow.startStep(task, 1);
    int number = workflow.proposeCommand(task, 1, build);
    assertThat(workflow.beginCommand(task, number)).isPresent();

    backend.close(); // The power went out while it ran.
    open();
    tasks.resume(task);
    workflow.startStep(task, 1);
    assertThat(commandRunner.run(project, task, number, stop -> {})).isEmpty();
    assertThat(executions.operation(task, number).status()).isEqualTo(OperationStatus.FAILED);
    assertThat(executions.operation(task, number).comment()).contains("Interrupted");
  }

  @Test
  void verificationsAreAskedOneByOneAndStartOverAfterAResume() {
    CommandInfo lint = declare("lint", true, "exit", "0");
    CommandInfo test = declare("test", false, "exit", "1");
    List<CommandInfo> verifications = List.of(lint, test);
    UUID task = executing(1);
    workflow.startStep(task, 1);
    propose(task, 1);
    workflow.finishStep(task, 1);

    assertThat(workflow.nextVerification(task, verifications))
        .as("lint is pre-approved")
        .isEqualTo(new NextMove(Kind.ASK, 2));
    workflow.ask(task, 2);
    tasks.approve(task, ApprovalKind.OPERATION, 2);
    assertThat(workflow.nextVerification(task, verifications).kind()).isEqualTo(Kind.FINISH);
    taskWorkflow.advance(task, TaskState.VALIDATING, null);
    assertThat(workflow.approvedVerifications(task)).containsExactly(1, 2);
    commandRunner.run(project, task, 1, stop -> {});
    assertThat(commandRunner.run(project, task, 2, stop -> {}))
        .hasValueSatisfying(result -> assertThat(result.exitCode()).isOne());
    assertThat(workflow.approvedVerifications(task)).isEmpty();

    taskWorkflow.fail(task, "VALIDATION_FAILED", "test failed", true, Actor.SYSTEM);
    tasks.resume(task);
    assertThat(workflow.nextVerification(task, verifications))
        .as("a new round, with new operations")
        .isEqualTo(new NextMove(Kind.ASK, 4));
    assertThat(executions.operations(task)).hasSize(4);
  }

  /** An approval the user gave in advance lasts only as long as the user keeps giving it. */
  @Test
  void aWithdrawnPreapprovalNoLongerLetsItsOperationRun() {
    CommandInfo free = declare("build", true, "print", "one");
    UUID task = executing(1);
    workflow.startStep(task, 1);
    int number = workflow.proposeCommand(task, 1, free);

    CommandInfo asked = declare("build", false, "print", "one");

    assertThat(commandRunner.run(project, task, number, stop -> {})).isEmpty();
    assertThat(executions.operation(task, number).status()).isEqualTo(OperationStatus.OUTDATED);
    assertThat(executions.operation(task, number).comment()).contains("pre-approved");
    int again = workflow.proposeCommand(task, 1, asked);
    assertThat(workflow.next(task, 1)).as("now it asks").isEqualTo(new NextMove(Kind.ASK, again));
  }

  @Test
  void anApprovalTheUserGaveByNumberDoesNotDependOnPreapproval() {
    CommandInfo asked = declare("build", false, "print", "one");
    UUID task = executing(1);
    workflow.startStep(task, 1);
    int number = workflow.proposeCommand(task, 1, asked);
    workflow.ask(task, number);
    declare("build", true, "print", "one");
    tasks.approve(task, ApprovalKind.OPERATION, number);
    declare("build", false, "print", "one");

    assertThat(commandRunner.run(project, task, number, stop -> {})).isPresent();
  }

  @Test
  @Timeout(40)
  void aShorterTimeLimitHoldsForWhatWasAlreadyApprovedAndALongerOneDoesNot() {
    UUID task = executing(1);
    workflow.startStep(task, 1);
    int cut = workflow.proposeCommand(task, 1, declare("slow", true, "sleep"));
    declare("slow", 1, true, "sleep");

    assertThat(commandRunner.run(project, task, cut, stop -> {}))
        .hasValueSatisfying(
            result -> assertThat(result.outcome()).isEqualTo(CommandResult.Outcome.TIMED_OUT));
    assertThat(executions.operation(task, cut).command().timeout())
        .as("the record has the limit that was applied")
        .isEqualTo(Duration.ofSeconds(1));

    int kept = workflow.proposeCommand(task, 1, declare("slow", 1, true, "sleep"));
    declare("slow", 50, true, "sleep");
    assertThat(commandRunner.run(project, task, kept, stop -> {}))
        .hasValueSatisfying(
            result -> assertThat(result.outcome()).isEqualTo(CommandResult.Outcome.TIMED_OUT));
  }

  /** The long window: one verification is approved in advance while another waits for hours. */
  @Test
  void whatChangedWhileAVerificationWaitedIsAskedAgainBeforeAnyOfThemRuns() {
    CommandInfo lint = declare("lint", true, "print", "lint");
    CommandInfo test = declare("test", false, "print", "test");
    CommandInfo unit = declare("unit", true, "print", "unit");
    UUID task = executing(1);
    workflow.startStep(task, 1);
    propose(task, 1);
    workflow.finishStep(task, 1);
    assertThat(workflow.nextVerification(task, List.of(lint, test, unit)))
        .isEqualTo(new NextMove(Kind.ASK, 2));
    workflow.ask(task, 2);

    lint = declare("lint", false, "print", "lint");
    backend.bean(CommandService.class).remove(project.id(), "unit");
    tasks.approve(task, ApprovalKind.OPERATION, 2);

    List<CommandInfo> now = List.of(lint, test);
    assertThat(workflow.nextVerification(task, now))
        .as("lint is asked for, as the user now wants")
        .isEqualTo(new NextMove(Kind.ASK, 4));
    assertThat(executions.operations(task))
        .extracting(OperationInfo::status)
        .containsExactly(
            OperationStatus.OUTDATED,
            OperationStatus.APPROVED,
            OperationStatus.OUTDATED,
            OperationStatus.PROPOSED);
    workflow.ask(task, 4);
    tasks.reject(task, ApprovalKind.OPERATION, 4, "Not today");
    assertThat(workflow.nextVerification(task, now).kind())
        .as("a rejected one is not asked for again")
        .isEqualTo(Kind.FINISH);
    taskWorkflow.advance(task, TaskState.VALIDATING, null);
    assertThat(workflow.approvedVerifications(task)).containsExactly(2);
  }

  private CommandInfo declare(String name, boolean preapproved, String... arguments) {
    return declare(name, 50, preapproved, arguments);
  }

  private CommandInfo declare(String name, int seconds, boolean preapproved, String... arguments) {
    CommandService commands = backend.bean(CommandService.class);
    commands.setEnabled(project.id(), true);
    return commands.declare(
        project.id(),
        new CommandDraft(name, CommandFixture.line(arguments), seconds, true, preapproved));
  }

  private UUID approved(int steps) {
    UUID task = tasks.create(project.id(), "Do it").id();
    taskWorkflow.advance(task, TaskState.ANALYZING, null);
    taskWorkflow.advance(task, TaskState.PLANNING, null);
    taskWorkflow.submitPlan(task, plan(steps));
    tasks.approve(task, ApprovalKind.PLAN, 1);
    return task;
  }

  private UUID executing(int steps) {
    UUID task = approved(steps);
    executions.start(task);
    return task;
  }

  private static PlanDraft plan(int steps) {
    return new PlanDraft(
        "The plan",
        java.util.stream.IntStream.rangeClosed(1, steps)
            .mapToObj(i -> new PlanDraft.Step("Step " + i, "Change files", List.of("a.txt")))
            .toList(),
        List.of(),
        List.of());
  }

  private void propose(UUID task, int step, ChangeDraft.File... files) {
    workflow.propose(
        task,
        step,
        preparer.prepare(project, List.of("a.txt"), new ChangeDraft("s", List.of(files))));
  }

  /** Proposes, approves and writes the change set of a step whose operation gets number 1. */
  private void done(UUID task, int step, ChangeDraft.File... files) {
    propose(task, step, files);
    workflow.ask(task, 1);
    tasks.approve(task, ApprovalKind.OPERATION, 1);
    runner.run(project, task, 1);
  }

  private List<EventRecord> events(UUID task) {
    EventLog log = backend.bean(EventLog.class);
    return log.after(0, log.newest(), task, 500);
  }

  private static ChangeDraft.File create(String path, String content) {
    return new ChangeDraft.File(ChangeAction.CREATE, path, content, List.of());
  }

  private static ChangeDraft.File modify(String path, String find, String replace) {
    return new ChangeDraft.File(
        ChangeAction.MODIFY, path, null, List.of(new ChangeDraft.Edit(find, replace)));
  }

  private static ChangeDraft.File delete(String path) {
    return new ChangeDraft.File(ChangeAction.DELETE, path, null, List.of());
  }

  private void write(String path, String content) throws IOException {
    Files.writeString(root.resolve(path), content);
  }
}
