package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.agents.AgentModelGateway.ExecutorInput;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandFixture;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeSetRunner;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionState;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * An approved plan carried out to its end with a scripted model, real files and real processes:
 * what waits for the user, what the model is told, and what it cannot make DocGen do (D-48).
 */
class ExecutionAgentsTest {

  private static final String SECRET = "aaaa-bbbb-cccc";

  @TempDir Path temp;

  private Path repository;
  private BackendContext backend;
  private TaskService tasks;
  private ExecutionService executions;
  private CommandService commands;
  private ScriptedModelGateway model;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    repository = Files.createDirectories(temp.resolve("repo"));
    write("a.txt", "a\npassword = " + SECRET + "\nend\n");
    write("old.txt", "old\n");
    write(".env", "TOKEN=" + SECRET);
    open();
    ProjectService projects = backend.bean(ProjectService.class);
    project = projects.create("shop", repository.toString()).id();
    projects.setRepositoryWriteAllowed(project, true);
    backend.bean(SettingsService.class).set(Settings.AI_MODEL, "scripted");
  }

  private void open() throws IOException {
    backend =
        BackendContext.start(
            temp.resolve("data"), BackendContext.AGENTS + "true", ScriptedModelGateway.ON);
    tasks = backend.bean(TaskService.class);
    executions = backend.bean(ExecutionService.class);
    commands = backend.bean(CommandService.class);
    model = backend.bean(ScriptedModelGateway.class);
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  @Test
  void everyChangeWaitsForItsApprovalAndTheTaskEnds() throws IOException {
    model
        .executorAsks("read_file", "a.txt")
        .executorProposes("[docgen] all good", modify("./a.txt", "end", "END"), delete("old.txt"))
        .executorProposes("a new file", create("src/b.txt", "b\n"));
    UUID id = approvedPlan(2);
    assertThat(tasks.get(id).state())
        .as("approving does not execute")
        .isEqualTo(TaskState.APPROVED);

    executions.start(id);
    waitForOperation(id, 1);
    assertThat(read("a.txt")).contains("end");
    assertThat(executions.operation(id, 1).summary())
        .as("the mark is DocGen's alone")
        .isEqualTo("(DocGen) all good");
    tasks.approve(id, ApprovalKind.OPERATION, 1);
    waitForOperation(id, 2);
    assertThat(read("a.txt")).contains("END", SECRET);
    assertThat(executions.operation(id, 2).kind()).isEqualTo(OperationKind.DELETION);
    assertThat(repository.resolve("old.txt")).exists();
    tasks.approve(id, ApprovalKind.OPERATION, 2);
    waitForOperation(id, 3);
    assertThat(repository.resolve("old.txt")).doesNotExist();
    tasks.approve(id, ApprovalKind.OPERATION, 3);

    TaskInfo done = waitFor(id, TaskState.COMPLETED);
    assertThat(read("src/b.txt")).isEqualTo("b\n");
    assertThat(done.progress().completedSteps()).isEqualTo(2);
    assertThat(executions.list(id).getFirst().state()).isEqualTo(ExecutionState.SUCCEEDED);
    assertThat(tasks.transitions(id).getLast().reason())
        .as("nothing is claimed that did not happen")
        .isEqualTo("the review found nothing serious; nothing was verified");
    ExecutorInput first = model.executorSeen().getFirst();
    assertThat(first.tools())
        .as("no command is declared")
        .extracting(AgentTool::name)
        .doesNotContain(RunCommandTool.NAME);
    assertThat(first.context().getFirst().title()).isEqualTo("a.txt");
    assertThat(model.executorSeen())
        .allSatisfy(input ->
            assertThat(input.context())
                .allSatisfy(item -> assertThat(item.content()).doesNotContain(SECRET)));
  }

  @Test
  void rejectedChangesComeBackWithTheUsersWordsAndNoSecret() {
    model
        .executorProposes("first", modify("a.txt", "end", "END"))
        .executorProposes("second", modify("a.txt", "end", "fin"));
    UUID id = approvedPlan(1);
    executions.start(id);
    waitForOperation(id, 1);

    tasks.reject(id, ApprovalKind.OPERATION, 1, "Use French");

    waitForOperation(id, 2);
    ExecutorInput again = model.executorSeen().getLast();
    assertThat(model.executorSeen().getFirst().work().feedback()).isNull();
    assertThat(again.work().feedback()).isEqualTo("Use French");
    assertThat(again.context().getFirst().title()).contains("rejected by the user");
    assertThat(again.context().getFirst().content())
        .contains("-end", "+END", "[REDACTED]")
        .doesNotContain(SECRET);
  }

  @Test
  void aProposalDocGenRefusesNeverReachesTheUser() {
    model
        .executorProposes("steal", modify(".env", "TOKEN", "X"))
        .executorProposes("escape", create("../out.txt", "x"))
        .executorProposes("fine", modify("a.txt", "end", "END"));
    UUID id = approvedPlan(1);
    executions.start(id);
    waitForOperation(id, 1);

    assertThat(executions.operation(id, 1).summary()).isEqualTo("fine");
    assertThat(model.executorSeen().getLast().context())
        .filteredOn(item -> item.title().equals("Your change set was refused"))
        .extracting(ContextItem::content)
        .hasSize(2)
        .first()
        .asString()
        .contains("credentials");
  }

  /** T-39: whatever a file told the model, it can only name what the user declared. */
  @Test
  void onlyTheNameOfADeclaredCommandRunsAndOnlyOncePerStep() {
    declare("hello", false, false, "print", "hi there");
    model
        .executorAsks("run_command", "hello; touch hacked")
        .executorAsks("run_command", "touch")
        .executorAsks("run_command", "hello")
        // After the approval the step starts again, and knows the result.
        .executorAsks("run_command", "hello")
        .executorProposes("nothing to do");
    UUID id = approvedPlan(1);
    executions.start(id);
    waitForOperation(id, 1);
    assertThat(executions.operation(id, 1).command().name()).isEqualTo("hello");
    assertThat(activity(id))
        .contains("executor TOOL FAILED", "executor FINISHED null")
        .doesNotContain("executor TOOL SUCCEEDED");
    tasks.approve(id, ApprovalKind.OPERATION, 1);

    waitFor(id, TaskState.COMPLETED);
    assertThat(executions.operations(id)).hasSize(1);
    List<ContextItem> last = model.executorSeen().getLast().context();
    assertThat(last)
        .filteredOn(item -> item.title().equals("run_command \"hello\""))
        .hasSize(2)
        .allSatisfy(item -> assertThat(item.content()).contains("exit code 0", "hi there"));
    assertThat(repository.resolve("hacked")).doesNotExist();
  }

  @Test
  void withCommandsOffTheToolDoesNotExistAndACallToItIsAudited() {
    declare("hello", true, false, "print", "hi");
    commands.setEnabled(project, false);
    model.executorAsks("run_command", "hello").executorProposes("nothing to do");
    UUID id = approvedPlan(1);
    executions.start(id);

    waitFor(id, TaskState.COMPLETED);
    assertThat(executions.operations(id)).isEmpty();
    assertThat(backend.bean(AuditService.class).forTask(id))
        .extracting(AuditEventInfo::action)
        .contains("TOOL_REFUSED")
        .doesNotContain("COMMAND_STARTED");
  }

  @Test
  void aRejectedCommandIsLeftOutAndAPreapprovedOneDoesNotAsk() {
    declare("ask", false, false, "print", "x");
    declare("free", true, false, "exit", "7");
    model
        .executorAsks("run_command", "free")
        .executorAsks("run_command", "ask")
        .executorAsks("run_command", "ask")
        .executorProposes("nothing to do");
    UUID id = approvedPlan(1);
    executions.start(id);
    waitForOperation(id, 2);
    assertThat(executions.operation(id, 1).command().exitCode()).isEqualTo(7);
    tasks.reject(id, ApprovalKind.OPERATION, 2, "Too slow");

    waitFor(id, TaskState.COMPLETED);
    assertThat(executions.operations(id))
        .extracting(OperationInfo::status)
        .containsExactly(OperationStatus.DONE, OperationStatus.REJECTED);
    assertThat(model.executorSeen().getLast().context())
        .extracting(ContextItem::content)
        .anySatisfy(text -> assertThat(text).contains("did not allow it", "Too slow"))
        .anySatisfy(text -> assertThat(text).contains("exit code 7"));
  }

  /** The model got its list of commands before the user changed their mind. */
  @Test
  void aPreapprovalWithdrawnWhileTheModelWorksMakesTheCommandAsk() {
    declare("free", true, false, "print", "x");
    model.executorAsksAfter(
        () -> declare("free", false, false, "print", "x"), "run_command", "free");
    UUID id = approvedPlan(1);
    executions.start(id);

    waitForOperation(id, 1);
    assertThat(executions.operation(id, 1).command().outcome()).as("it did not run").isNull();
  }

  @Test
  void aFailedVerificationFailsTheTaskAndAFixAndAResumeCompleteIt() throws IOException {
    // Passes once the file it looks for exists: "exists" exits with 1 until then.
    declare("check", true, true, "exists", "fixed.txt");
    model.executorProposes("change", modify("a.txt", "end", "END"));
    UUID id = approvedPlan(1);
    executions.start(id);
    waitForOperation(id, 1);
    tasks.approve(id, ApprovalKind.OPERATION, 1);

    TaskInfo failed = waitFor(id, TaskState.FAILED);
    assertThat(failed.failure().code()).isEqualTo(TaskWorkflow.VALIDATION_FAILED);
    assertThat(failed.failure().message()).contains("check (exit code 1)");
    assertThat(failed.failure().recoverable()).isTrue();

    write("fixed.txt", "");
    write("a.txt", "changed by hand too\n");
    tasks.resume(id);
    waitFor(id, TaskState.COMPLETED);
    assertThat(tasks.transitions(id))
        .extracting(transition -> String.valueOf(transition.reason()))
        .contains("verified by check");
    assertThat(model.executorSeen()).as("the steps were not done again").hasSize(1);
  }

  @Test
  void cancellingEndsTheCommandThatRuns() throws Exception {
    Path pid = temp.resolve("pid");
    declare("slow", true, false, "family", pid.toString());
    model.executorAsks("run_command", "slow");
    UUID id = approvedPlan(1);
    executions.start(id);
    long child = pidIn(pid);

    tasks.cancel(id);

    waitUntil(() -> !ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false));
    waitUntil(() -> executions.operation(id, 1).status().isFinal());
    assertThat(tasks.get(id).state()).isEqualTo(TaskState.CANCELLED);
    assertThat(executions.list(id).getFirst().state()).isEqualTo(ExecutionState.CANCELLED);
  }

  @Test
  void closingDocGenStopsTheCommandAndAResumeAsksForItAgain() throws Exception {
    Path pid = temp.resolve("pid");
    declare("slow", true, false, "family", pid.toString());
    model.executorAsks("run_command", "slow");
    UUID id = approvedPlan(1);
    executions.start(id);
    long child = pidIn(pid);

    backend.close();
    assertThat(ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false)).isFalse();
    open();
    assertThat(tasks.get(id).failure().code()).isEqualTo(TaskWorkflow.INTERRUPTED);

    declare("slow", false, false, "print", "quick now");
    model.executorAsks("run_command", "slow").executorProposes("nothing to do");
    tasks.resume(id);
    waitForOperation(id, 2);
    tasks.approve(id, ApprovalKind.OPERATION, 2);
    // The step starts again after the approval; the answer above is taken by that run.
    waitFor(id, TaskState.COMPLETED);
  }

  /** The disk fails in the write and again in the undo: the failure says what is left changed. */
  @Test
  void aHalfDoneChangeSetIsReportedWithItsFilesAndTheResumeFinishesIt() throws IOException {
    write("a.txt", "a\n");
    model.executorProposes("change", modify("a.txt", "a", "A"), modify("old.txt", "old", "OLD"));
    UUID id = approvedPlan(1);
    executions.start(id);
    waitForOperation(id, 1);
    Object applier = ReflectionTestUtils.getField(backend.bean(ChangeSetRunner.class), "applier");
    AuthorizedWriter real = backend.bean(AuthorizedWriter.class);
    AuthorizedWriter failing = spy(real);
    UncheckedIOException full =
        new UncheckedIOException(new IOException("No space left on device"));
    doThrow(full)
        .when(failing)
        .writeChange(any(), any(), eq("old.txt"), any(), any(), any(), anyBoolean());
    doThrow(full)
        .when(failing)
        .writeChange(any(), any(), eq("a.txt"), eq("a\n"), any(), any(), anyBoolean());
    ReflectionTestUtils.setField(applier, "writer", failing);

    tasks.approve(id, ApprovalKind.OPERATION, 1);

    TaskInfo.Failure failure = waitFor(id, TaskState.FAILED).failure();
    assertThat(failure.code()).isEqualTo(ExecutionFlow.ROLLBACK_INCOMPLETE);
    assertThat(failure.message())
        .contains("1 file could not be put back: a.txt")
        .doesNotContain("old.txt");
    assertThat(failure.recoverable()).isTrue();
    assertThat(read("a.txt")).isEqualTo("A\n");

    ReflectionTestUtils.setField(applier, "writer", real);
    tasks.resume(id);
    waitFor(id, TaskState.COMPLETED);
    assertThat(read("old.txt")).isEqualTo("OLD\n");
    assertThat(executions.operations(id)).as("asked only once").hasSize(1);
  }

  @Test
  void anApprovedChangeThatCouldNotBeWrittenIsWrittenByTheResume() throws IOException {
    model.executorProposes("change", modify("a.txt", "end", "END"));
    UUID id = approvedPlan(1);
    executions.start(id);
    waitForOperation(id, 1);
    ProjectService projects = backend.bean(ProjectService.class);
    projects.setRepositoryWriteAllowed(project, false);
    tasks.approve(id, ApprovalKind.OPERATION, 1);

    assertThat(waitFor(id, TaskState.FAILED).failure().code()).isEqualTo("WRITE_NOT_ALLOWED");
    assertThat(read("a.txt")).contains("end");

    projects.setRepositoryWriteAllowed(project, true);
    tasks.resume(id);
    waitFor(id, TaskState.COMPLETED);
    assertThat(read("a.txt")).contains("END");
    assertThat(executions.operations(id)).as("asked only once").hasSize(1);
  }

  @Test
  void aNewPlanAfterAConflictKnowsWhatIsAlreadyDone() throws IOException {
    model.executorProposes("change", modify("a.txt", "end", "END"));
    UUID id = approvedPlan(2);
    executions.start(id);
    waitForOperation(id, 1);
    // The second step has no script: it fails there.
    tasks.approve(id, ApprovalKind.OPERATION, 1);
    waitFor(id, TaskState.FAILED);
    write("a.txt", "mine\n");
    assertThatThrownBy(() -> tasks.resume(id)).isInstanceOf(TaskException.class);

    model.thenPlan(plan(1));
    tasks.replan(id);
    waitFor(id, TaskState.WAITING_APPROVAL);

    assertThat(model.seen().getLast().context().getFirst())
        .satisfies(item -> {
          assertThat(item.title()).contains("Already on disk");
          assertThat(item.content()).contains("Step 1", "modify a.txt");
        });
  }

  private UUID approvedPlan(int steps) {
    model.thenPlan(plan(steps));
    UUID id = backend.bean(Orchestrator.class).submit(project, "Change the files", null).id();
    waitFor(id, TaskState.WAITING_APPROVAL);
    tasks.approve(id, ApprovalKind.PLAN, 1);
    return id;
  }

  private static PlanDraft plan(int steps) {
    return new PlanDraft(
        "Do it",
        IntStream.rangeClosed(1, steps)
            .mapToObj(i -> new PlanDraft.Step("Step " + i, "Change a.txt", List.of("a.txt")))
            .toList(),
        List.of(),
        List.of());
  }

  private void declare(
      String name, boolean preapproved, boolean verification, String... arguments) {
    commands.declare(
        project,
        new CommandDraft(name, CommandFixture.line(arguments), 50, verification, preapproved));
    commands.setEnabled(project, true);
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

  private List<String> activity(UUID task) {
    return backend.bean(AgentActivityLog.class).list(task, 0, 100).stream()
        .map(line -> line.agentId() + " " + line.kind() + " " + line.outcome())
        .toList();
  }

  private void waitForOperation(UUID id, int number) {
    waitFor(
        id,
        task ->
            task.pendingApproval() != null
                && task.pendingApproval().kind() == ApprovalKind.OPERATION
                && task.pendingApproval().version() == number);
  }

  private TaskInfo waitFor(UUID id, TaskState state) {
    return waitFor(id, task -> task.state() == state);
  }

  private TaskInfo waitFor(UUID id, Predicate<TaskInfo> reached) {
    waitUntil(() -> {
      TaskInfo task = tasks.get(id);
      boolean there = reached.test(task);
      assertThat(there || task.state() != TaskState.FAILED).as("failed: " + task).isTrue();
      return there;
    });
    return tasks.get(id);
  }

  private interface Condition {
    boolean holds() throws Exception;
  }

  private static void waitUntil(Condition condition) {
    long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
    try {
      while (!condition.holds()) {
        assertThat(System.nanoTime()).as("waited too long").isLessThan(deadline);
        Thread.sleep(20);
      }
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static long pidIn(Path file) throws IOException {
    waitUntil(() -> Files.exists(file) && Files.size(file) > 0);
    return Long.parseLong(Files.readString(file));
  }

  private String read(String path) throws IOException {
    return Files.readString(repository.resolve(path));
  }

  private void write(String path, String content) throws IOException {
    Path file = repository.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }
}
