package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.agents.AgentModelGateway.PlannerInput;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A task from the request to a plan waiting for approval, with a scripted model: the loop, its
 * limits, and every way it can end (D-47).
 */
class OrchestratorTest {

  private static final String SECRET = "aaaa-bbbb-cccc";

  @TempDir Path temp;

  private Path repository;
  private BackendContext backend;
  private TaskService tasks;
  private Orchestrator orchestrator;
  private ScriptedModelGateway model;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    repository = Files.createDirectories(temp.resolve("repo"));
    write("README.md", "# Shop\n");
    write("src/Login.java", "class Login {\n  void login() {}\n}\n");
    write("src/login.properties", "password = " + SECRET + "\n");
    write(".env", "login=" + SECRET);
    write(".gitignore", "drafts/\n");
    write("drafts/login.md", "login draft nobody shared");
    open();
    project = backend.bean(ProjectService.class).create("shop", repository.toString()).id();
    backend.bean(SettingsService.class).set(Settings.AI_MODEL, "scripted");
  }

  private void open() throws IOException {
    backend =
        BackendContext.start(
            temp.resolve("data"), BackendContext.AGENTS + "true", ScriptedModelGateway.ON);
    tasks = backend.bean(TaskService.class);
    orchestrator = backend.bean(Orchestrator.class);
    model = backend.bean(ScriptedModelGateway.class);
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  @Test
  void aRequestBecomesAPlanThatWaitsForApproval() {
    model.thenAsk("read_file", "src/Login.java").thenPlan(plan("src/Login.java", ".env"));

    TaskInfo created = orchestrator.submit(project, "Add login with JWT", null);
    assertThat(created.state()).isEqualTo(TaskState.CREATED);
    assertThat(created.model()).isEqualTo("scripted");
    TaskInfo task = waitFor(created.id(), TaskState.WAITING_APPROVAL);

    assertThat(task.pendingApproval().kind()).isEqualTo(ApprovalKind.PLAN);
    PlanInfo plan = tasks.plan(task.id());
    assertThat(plan.version()).isEqualTo(1);
    assertThat(plan.risks().getFirst()).startsWith("[DocGen] ").contains(".env");
    assertThat(plan.risks()).contains("a risk of the model");
    assertThat(tasks.transitions(task.id()))
        .extracting(t -> t.to())
        .containsExactly(
            TaskState.CREATED, TaskState.ANALYZING, TaskState.PLANNING, TaskState.WAITING_APPROVAL);
    // The task waits from the moment its plan is kept. The Planner leaves right after that.
    waitFor(task.id(), any -> activity(task.id()).contains("planner FINISHED null"));
    assertThat(activity(task.id()))
        .containsExactly(
            "orchestrator STARTED null",
            "orchestrator FINISHED null",
            "planner STARTED null",
            "planner TOOL SUCCEEDED",
            "planner FINISHED null");
    assertThat(orchestrator.agents()).allMatch(agent -> agent.currentTaskId() == null);
  }

  @Test
  void theModelSeesTheProjectTheNotesAndTheCodeButNothingHidden() {
    backend
        .bean(MemoryService.class)
        .create(
            new NoteContent(
                MemoryCategory.DECISION,
                project,
                "Login decision",
                "Login uses sessions.\npassword = " + SECRET));
    model
        .thenAsk("list_files", "")
        .thenAsk("read_file", ".env")
        .thenAsk("read_file", "drafts/login.md")
        .thenAsk("search_code", "login password")
        .thenPlan(plan("src/Login.java"));

    waitFor(orchestrator.submit(project, "login", null).id(), TaskState.WAITING_APPROVAL);

    List<PlannerInput> seen = model.seen();
    assertThat(seen).hasSize(5);
    assertThat(seen.getFirst().context())
        .extracting(ContextItem::kind)
        .contains(ContextItem.Kind.PROJECT, ContextItem.Kind.NOTE, ContextItem.Kind.SNIPPET);
    assertThat(seen).extracting(PlannerInput::stepsLeft).containsExactly(8, 7, 6, 5, 4);
    assertThat(seen.getLast().context())
        .allSatisfy(item -> assertThat(item.content()).doesNotContain(SECRET, "nobody shared"));
    // The only place a hidden path shows up is the answer to the model that named it.
    assertThat(seen.getLast().context())
        .filteredOn(item -> item.kind() != ContextItem.Kind.NOTICE)
        .allSatisfy(item -> assertThat(item.content()).doesNotContain(".env", "drafts"));
    assertThat(seen.getLast().context())
        .filteredOn(item -> item.title().contains(".env"))
        .singleElement()
        .satisfies(item -> assertThat(item.kind()).isEqualTo(ContextItem.Kind.NOTICE));
  }

  @Test
  void aToolTheAgentDoesNotHaveIsRefusedAuditedAndToldToTheModel() {
    model.thenAsk("run_command", "rm -rf /").thenPlan(plan("README.md"));

    TaskInfo task =
        waitFor(orchestrator.submit(project, "clean", null).id(), TaskState.WAITING_APPROVAL);

    assertThat(activity(task.id())).contains("planner TOOL REFUSED");
    assertThat(backend.bean(AuditService.class).forTask(task.id()))
        .extracting(AuditEventInfo::action)
        .contains("TOOL_REFUSED");
    assertThat(model.seen().getLast().context().getLast().content())
        .startsWith("Refused.")
        .contains("list_files", "read_file", "search_code", "search_memory");
  }

  @Test
  void aRejectedPlanIsPlannedAgainWithTheUsersWords() {
    model.thenPlan(plan("src/Login.java")).thenPlan(plan("README.md"));
    UUID id = orchestrator.submit(project, "Add login", null).id();
    waitFor(id, TaskState.WAITING_APPROVAL);

    tasks.reject(id, ApprovalKind.PLAN, 1, "Only touch the README");
    waitFor(id, task -> task.pendingApproval() != null && task.pendingApproval().version() == 2);

    assertThat(tasks.plan(id).steps().getFirst().files()).containsExactly("README.md");
    PlannerInput again = model.seen().getLast();
    assertThat(model.seen().getFirst().feedback()).isNull();
    assertThat(again.feedback()).isEqualTo("Only touch the README");
    assertThat(again.context().getFirst())
        .satisfies(item -> {
          assertThat(item.kind()).isEqualTo(ContextItem.Kind.PLAN);
          assertThat(item.content()).contains("src/Login.java");
        });
  }

  @Test
  void aPlanWithAPathOutsideTheProjectGoesBackToTheModel() {
    model.thenPlan(plan("../../etc/passwd")).thenPlan(plan("./src/Login.java"));

    UUID id = orchestrator.submit(project, "Add login", null).id();
    waitFor(id, TaskState.WAITING_APPROVAL);

    assertThat(tasks.plan(id).version()).isEqualTo(1);
    assertThat(tasks.plan(id).steps().getFirst().files()).containsExactly("src/Login.java");
    assertThat(model.seen().getLast().context().getLast().title()).contains("refused");
  }

  @Test
  void aModelThatNeverGetsThereFailsTheTaskWithACode() {
    for (int i = 0; i < 8; i++) {
      model.thenAsk("list_files", "");
    }
    UUID endless = orchestrator.submit(project, "loop", null).id();
    TaskInfo limited = waitFor(endless, TaskState.FAILED);
    assertThat(limited.failure().code()).isEqualTo(AgentFailure.STEP_LIMIT);
    assertThat(limited.failure().recoverable()).isTrue();

    for (int i = 0; i < 8; i++) {
      model.thenPlan(plan("/etc/passwd"));
    }
    UUID invalid = orchestrator.submit(project, "invalid", null).id();
    assertThat(waitFor(invalid, TaskState.FAILED).failure().code())
        .isEqualTo(AgentFailure.OUTPUT_INVALID);

    model.thenPlan(plan("README.md"));
    tasks.resume(endless);
    waitFor(endless, TaskState.WAITING_APPROVAL);
  }

  @Test
  void cancellingStopsTheModelAndTheNextTaskRuns() throws Exception {
    CountDownLatch thinking = new CountDownLatch(1);
    model.thenHang(thinking).thenPlan(plan("README.md"));
    UUID first = orchestrator.submit(project, "first", null).id();
    assertThat(thinking.await(20, TimeUnit.SECONDS)).isTrue();
    UUID second = orchestrator.submit(project, "second", null).id();
    assertThat(orchestrator.agents())
        .filteredOn(agent -> first.equals(agent.currentTaskId()))
        .extracting(agent -> agent.definition().id())
        .contains("planner");

    assertThat(tasks.cancel(first).state()).isEqualTo(TaskState.CANCELLED);

    waitFor(second, TaskState.WAITING_APPROVAL);
    assertThat(tasks.get(first).state()).isEqualTo(TaskState.CANCELLED);
    assertThat(activity(first)).endsWith("planner FINISHED null");
  }

  @Test
  void closingDocGenInterruptsTheTasksAndAResumeGoesOn() throws Exception {
    CountDownLatch thinking = new CountDownLatch(1);
    model.thenHang(thinking);
    UUID running = orchestrator.submit(project, "running", null).id();
    assertThat(thinking.await(20, TimeUnit.SECONDS)).isTrue();
    UUID queued = orchestrator.submit(project, "queued", null).id();

    backend.close();
    open();

    for (UUID id : List.of(running, queued)) {
      assertThat(tasks.get(id).state()).isEqualTo(TaskState.FAILED);
      assertThat(tasks.get(id).failure().code()).isEqualTo(TaskWorkflow.INTERRUPTED);
      // Marked on the way out, not found by the recovery of the next start.
      assertThat(tasks.get(id).failure().message()).contains("stopped working");
    }
    model.thenPlan(plan("README.md"));
    assertThat(tasks.resume(running).state()).isEqualTo(TaskState.PLANNING);
    waitFor(running, TaskState.WAITING_APPROVAL);
  }

  @Test
  void interruptLeavesTheTaskResumable() throws Exception {
    CountDownLatch thinking = new CountDownLatch(1);
    model.thenHang(thinking);
    UUID id = orchestrator.submit(project, "slow", null).id();
    assertThat(thinking.await(20, TimeUnit.SECONDS)).isTrue();

    orchestrator.interrupt(id);

    TaskInfo task = waitFor(id, TaskState.FAILED);
    assertThat(task.failure().code()).isEqualTo(TaskWorkflow.INTERRUPTED);
    assertThat(task.failure().recoverable()).isTrue();
  }

  @Test
  void whatIsMissingIsSaidBeforeOrWithACode() throws IOException {
    backend.bean(SettingsService.class).set(Settings.AI_MODEL, "");
    assertThatThrownBy(() -> orchestrator.submit(project, "x", null))
        .isInstanceOfSatisfying(
            AgentException.class,
            e -> assertThat(e.reason()).isEqualTo(AgentException.Reason.MODEL_NOT_CHOSEN));
    assertThatThrownBy(() -> orchestrator.submit(project, "x", "bad name"))
        .isInstanceOfSatisfying(
            AgentException.class,
            e -> assertThat(e.reason()).isEqualTo(AgentException.Reason.INVALID_MODEL));
    assertThat(tasks.list(TaskQuery.firstPage()).items()).isEmpty();

    model.thenFail(new IllegalStateException("a bug"));
    UUID bug = orchestrator.submit(project, "x", "named").id();
    assertThat(waitFor(bug, TaskState.FAILED).failure())
        .satisfies(failure -> {
          assertThat(failure.code()).isEqualTo(AgentFailure.INTERNAL_ERROR);
          assertThat(failure.message()).doesNotContain("a bug");
        });

    Files.move(repository, temp.resolve("moved"));
    UUID gone = orchestrator.submit(project, "x", "named").id();
    assertThat(waitFor(gone, TaskState.FAILED).failure().code())
        .isEqualTo(AgentFailure.REPOSITORY_UNAVAILABLE);
  }

  private List<String> activity(UUID task) {
    return backend.bean(AgentActivityLog.class).list(task, 0, 100).stream()
        .map(line -> line.agentId() + " " + line.kind() + " " + line.outcome())
        .toList();
  }

  private TaskInfo waitFor(UUID id, TaskState state) {
    return waitFor(id, task -> task.state() == state);
  }

  private TaskInfo waitFor(UUID id, Predicate<TaskInfo> reached) {
    long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
    TaskInfo task = tasks.get(id);
    while (!reached.test(task)) {
      assertThat(System.nanoTime()).as("still " + task).isLessThan(deadline);
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
      task = tasks.get(id);
    }
    return task;
  }

  private static PlanDraft plan(String... files) {
    return new PlanDraft(
        "Do it",
        List.of(new PlanDraft.Step("First", "Change the files", List.of(files))),
        List.of("a risk of the model"),
        List.of("it works"));
  }

  private void write(String path, String content) throws IOException {
    Path file = repository.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }
}
