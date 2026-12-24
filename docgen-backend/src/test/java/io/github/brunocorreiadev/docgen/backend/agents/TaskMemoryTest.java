package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandFixture;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.LogEntry;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemorySearch;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteDetail;
import io.github.brunocorreiadev.docgen.backend.memory.NoteInfo;
import io.github.brunocorreiadev.docgen.backend.memory.NoteOrigin;
import io.github.brunocorreiadev.docgen.backend.memory.NoteQuery;
import io.github.brunocorreiadev.docgen.backend.memory.NoteState;
import io.github.brunocorreiadev.docgen.backend.memory.NoteStore;
import io.github.brunocorreiadev.docgen.backend.memory.VaultConnection;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingCategory;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSeverity;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSource;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewService;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewState;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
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
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What a task leaves in the memory says what became of the task, and nothing a task may not say
 * (D-49): the report and the proposals exist if, and only if, the task completed, and none of them
 * carries a secret out of the task's own record.
 */
class TaskMemoryTest {

  private static final String SECRET = "aaaa-bbbb-cccc";
  private static final NoteDraft PROPOSAL =
      new NoteDraft(MemoryCategory.DECISION, "The app is called Shop", "It sells books.");

  @TempDir Path temp;

  private Path repository;
  private Path vault;
  private BackendContext backend;
  private TaskService tasks;
  private ExecutionService executions;
  private MemoryService memory;
  private ScriptedModelGateway model;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    repository = Files.createDirectories(temp.resolve("repo")).toRealPath();
    vault = Files.createDirectories(temp.resolve("vault")).toRealPath();
    write("src/App.java", "class App {}\n");
    open();
    ProjectService projects = backend.bean(ProjectService.class);
    project = projects.create("shop", repository.toString()).id();
    projects.setRepositoryWriteAllowed(project, true);
    backend.bean(SettingsService.class).set(Settings.AI_MODEL, "scripted");
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  // ---------- The memory says what became of the task ----------

  @Test
  void aCompletedTaskLeavesOneReportThatSaysHowItEnded() throws IOException {
    model.memoryProposes(PROPOSAL);
    UUID id = changed("Rename the app");
    waitFor(id, TaskState.COMPLETED);

    NoteDetail report = report(id);
    assertThat(report.body()).startsWith("Completed: " + ending(id) + ".\n");
    assertThat(report.info().state()).isEqualTo(NoteState.ACTIVE);
    assertThat(proposals(id)).extracting(NoteInfo::title).containsExactly(PROPOSAL.title());
    assertThat(found("rename")).containsExactly(report.info().id());

    restart(); // The worker is joined: what follows the end of a task is done too.
    assertThat(report(id).info().store()).isEqualTo(NoteStore.VAULT);
    assertThat(vaultFiles()).hasSize(1);
    assertThat(Files.readString(vaultFiles().getFirst())).contains("Completed: ");
  }

  @Test
  void aTaskCancelledWhileTheMemoryAgentWorksLeavesNothing() throws Exception {
    UUID id = changedUntilTheMemoryAgentWorks();

    tasks.cancel(id);
    restart();

    assertThat(tasks.get(id).state()).isEqualTo(TaskState.CANCELLED);
    assertNothingIsKept(id);
  }

  @Test
  void aTaskCancelledAsTheProposalsArriveLeavesNothing() throws IOException {
    UUID[] id = new UUID[1];
    CountDownLatch known = new CountDownLatch(1);
    model.memoryProposesAfter(
        () -> {
          await(known);
          tasks.cancel(id[0]);
        },
        PROPOSAL);
    id[0] = changed("Rename the app");
    known.countDown();
    waitUntil(() -> tasks.get(id[0]).state() == TaskState.CANCELLED);
    restart();

    assertNothingIsKept(id[0]);
  }

  /** The last check for a cancellation is over, and the end of the task has not been reached. */
  @Test
  void aTaskCancelledBetweenItsReportAndItsEndLeavesNothing() throws Exception {
    UUID id = changedUntilTheMemoryAgentWorks();
    ProjectInfo opened = backend.bean(ProjectService.class).open(project).project();
    ExecutionInfo execution = executions.list(id).getLast();
    ResultEvidence.Known known = backend.bean(ResultEvidence.class).about(opened, execution);

    assertThatThrownBy(() ->
            backend
                .bean(ClosingMemory.class)
                .keep(
                    new AgentRun(id),
                    tasks.get(id),
                    opened,
                    new ClosingMemory.Ending(execution, known, "all is well"),
                    List.of(PROPOSAL),
                    () -> {
                      CompletableFuture.runAsync(() -> tasks.cancel(id)).join();
                      backend.bean(TaskWorkflow.class).advance(id, TaskState.COMPLETED, "ended");
                    }))
        .isInstanceOf(TaskException.class);
    restart();

    assertThat(tasks.get(id).state()).isEqualTo(TaskState.CANCELLED);
    assertNothingIsKept(id);
  }

  @Test
  void anInterruptedEndLeavesNothingAndTheResumeLeavesOneReport() throws Exception {
    UUID id = changedUntilTheMemoryAgentWorks();

    restart();

    TaskInfo.Failure failure = tasks.get(id).failure();
    assertThat(failure.code()).isEqualTo(TaskWorkflow.INTERRUPTED);
    assertThat(failure.recoverable()).isTrue();
    assertNothingIsKept(id);

    model.memoryProposes(PROPOSAL);
    tasks.resume(id);
    waitFor(id, TaskState.COMPLETED);
    restart();
    assertThat(report(id).body()).startsWith("Completed: " + ending(id) + ".\n");
    assertThat(proposals(id)).extracting(NoteInfo::title).containsExactly(PROPOSAL.title());
    assertThat(vaultFiles()).as("one report").hasSize(1);
    assertThat(found("rename")).containsExactly(report(id).info().id());
  }

  @Test
  void aMemoryAgentThatFailsCostsNeitherTheEndNorTheReport() {
    model.memoryFails(new AgentFailure("ENGINE_UNAVAILABLE", "no engine"));
    UUID id = changed("Rename the app");
    waitFor(id, TaskState.COMPLETED);

    assertThat(report(id).body()).startsWith("Completed: ");
    assertThat(proposals(id)).isEmpty();
    assertThat(log(id)).contains("No note was proposed: no engine");
  }

  @Test
  void aMemoryThatCannotBeWrittenDoesNotFailTheTask() {
    JdbcTemplate jdbc = backend.bean(JdbcTemplate.class);
    model.memoryProposesAfter(
        () -> jdbc.execute("ALTER TABLE memory_note RENAME TO memory_note_gone"), PROPOSAL);
    UUID id = changed("Rename the app");
    waitFor(id, TaskState.COMPLETED);
    jdbc.execute("ALTER TABLE memory_note_gone RENAME TO memory_note");

    assertThat(notes(id)).isEmpty();
    assertThat(log(id)).anyMatch(line -> line.startsWith("The report of the task was not saved: "));
  }

  @Test
  void theReportIsAboutTheFilesAsTheyAreWhenTheTaskEnds() throws IOException {
    write("fixed.txt", "");
    CommandService commands = backend.bean(CommandService.class);
    commands.declare(
        project,
        new CommandDraft("check", CommandFixture.line("exists", "fixed.txt"), 50, true, true));
    commands.setEnabled(project, true);
    model.memoryProposesAfter(() -> write("src/App.java", "class Shop { int byHand; }\n"));
    UUID id = changed("Rename the app");
    waitFor(id, TaskState.COMPLETED);

    assertThat(report(id).body())
        .contains("- check: passed earlier, not known to hold for these files")
        .startsWith("Completed: " + ending(id) + ".\n");
    assertThat(ending(id)).contains("the files may have changed after the review");
  }

  // ---------- Nothing the task may not say ----------

  @Test
  void aSecretOfTheRequestStaysInTheRequest() throws IOException {
    String request = "password=" + SECRET + "\nRename the app\nsecret:\n" + SECRET;
    // The value would be cut in the middle: what is left of it is no longer known for a secret.
    String finding = "x".repeat(385) + " password=" + SECRET;
    model
        .reviewerFinds(
            "Fine",
            new Finding(
                FindingSource.MODEL,
                FindingCategory.QUALITY,
                FindingSeverity.LOW,
                null,
                finding,
                null))
        .memoryProposes(
            new NoteDraft(MemoryCategory.PROBLEM, "Login fails", "The password=" + SECRET + "."),
            new NoteDraft(MemoryCategory.CONTEXT, "Where secret=" + SECRET, "In the vault."));
    UUID id = changed(request);
    waitFor(id, TaskState.COMPLETED);
    restart();

    NoteDetail report = report(id);
    assertThat(report.info().title())
        .isEqualTo(
            "Task "
                + id.toString().substring(0, 8)
                + ": password=[REDACTED] Rename the app secret: [REDACTED]");
    assertThat(report.body()).contains("> password=[REDACTED]\n> Rename the app\n");
    assertThat(proposals(id)).hasSize(2);
    for (NoteInfo note : notes(id)) {
      assertThat(note.title()).doesNotContain("aaaa");
      assertThat(memory.get(note.id()).body()).doesNotContain("aaaa");
    }
    Path file = vaultFiles().getFirst();
    assertThat(file.getFileName().toString()).doesNotContain("aaaa").contains("Rename the app");
    assertThat(Files.readString(file)).doesNotContain("aaaa").contains("Rename the app");
    assertThat(found("aaaa")).isEmpty();
    assertThat(found("rename")).containsExactly(report.info().id());
    assertThat(log(id)).noneMatch(line -> line.contains("Proposed") && line.contains("aaaa"));
    assertThat(tasks.get(id).request()).as("what the user asked is kept").isEqualTo(request);
  }

  @Test
  void aNewReviewIsNotShownTheReportWhoseTitleWasRedacted() {
    UUID id = changed("password=" + SECRET + " rename the app");
    waitFor(id, TaskState.COMPLETED);
    assertThat(report(id).info().title()).contains("[REDACTED]");

    int number = backend.bean(Orchestrator.class).requestReview(id).number();
    ReviewService reviews = backend.bean(ReviewService.class);
    waitUntil(() -> reviews.get(id, number).state() != ReviewState.RUNNING);

    assertThat(reviews.get(id, number).state()).isEqualTo(ReviewState.DONE);
    assertThat(model.seenBy("reviewer").getLast().context())
        .noneMatch(item -> item.title().contains("SESSION"));
  }

  // ---------- Helpers ----------

  private void assertNothingIsKept(UUID id) throws IOException {
    assertThat(notes(id)).as("in the catalog").isEmpty();
    assertThat(vaultFiles()).as("in the vault").isEmpty();
    assertThat(found("rename")).as("by a search").isEmpty();
    memory.sync();
    assertThat(notes(id)).as("after a scan of the vault").isEmpty();
  }

  private UUID changedUntilTheMemoryAgentWorks() {
    CountDownLatch reached = new CountDownLatch(1);
    model.memoryHangs(reached);
    UUID id = changed("Rename the app");
    await(reached);
    assertThat(tasks.get(id).state()).isEqualTo(TaskState.REVIEWING);
    return id;
  }

  /** A task whose one step changed src/App.java, with the change approved. */
  private UUID changed(String request) {
    model
        .thenPlan(
            new PlanDraft(
                "Rename it",
                List.of(new PlanDraft.Step("Rename", "App to Shop", List.of("src/App.java"))),
                List.of(),
                List.of("It has a new name")))
        .executorProposes(
            "renamed",
            new ChangeDraft.File(
                ChangeAction.MODIFY,
                "src/App.java",
                null,
                List.of(new ChangeDraft.Edit("class App {}", "class Shop {}"))));
    UUID id = backend.bean(Orchestrator.class).submit(project, request, null).id();
    waitFor(id, TaskState.WAITING_APPROVAL);
    tasks.approve(id, ApprovalKind.PLAN, 1);
    executions.start(id);
    waitUntil(() -> {
      TaskInfo.PendingApproval pending = tasks.get(id).pendingApproval();
      return pending != null && pending.kind() == ApprovalKind.OPERATION;
    });
    tasks.approve(id, ApprovalKind.OPERATION, 1);
    return id;
  }

  private void open() throws IOException {
    backend =
        BackendContext.start(
            temp.resolve("data"), BackendContext.AGENTS + "true", ScriptedModelGateway.ON);
    tasks = backend.bean(TaskService.class);
    executions = backend.bean(ExecutionService.class);
    memory = backend.bean(MemoryService.class);
    model = backend.bean(ScriptedModelGateway.class);
  }

  /** Stops DocGen, which waits for the Orchestrator's thread, and starts it again. */
  private void restart() throws IOException {
    backend.close();
    open();
  }

  private List<NoteInfo> notes(UUID task) {
    return memory.list(new NoteQuery(project, null, null, null, 50, null)).items().stream()
        .filter(note -> task.equals(note.taskId()))
        .toList();
  }

  private NoteDetail report(UUID task) {
    List<NoteInfo> reports =
        notes(task).stream().filter(note -> note.origin() == NoteOrigin.TASK).toList();
    assertThat(reports).hasSize(1);
    return memory.get(reports.getFirst().id());
  }

  private List<NoteInfo> proposals(UUID task) {
    List<NoteInfo> proposals =
        notes(task).stream().filter(note -> note.origin() == NoteOrigin.AGENT).toList();
    assertThat(proposals).allMatch(note -> note.state() == NoteState.PROPOSED);
    return proposals;
  }

  private List<UUID> found(String text) {
    return memory.search(MemorySearch.of(text)).hits().stream()
        .map(hit -> hit.note().id())
        .toList();
  }

  private List<Path> vaultFiles() throws IOException {
    try (Stream<Path> files = Files.walk(vault)) {
      return files.filter(Files::isRegularFile).toList();
    }
  }

  private String ending(UUID task) {
    return tasks.transitions(task).getLast().reason();
  }

  private List<String> log(UUID task) {
    return executions.log(executions.list(task).getLast().id(), 0, 200).stream()
        .map(LogEntry::message)
        .toList();
  }

  private void waitFor(UUID id, TaskState state) {
    waitUntil(() -> {
      TaskInfo task = tasks.get(id);
      assertThat(task.state() == state || !task.state().isFinal()).as("ended: " + task).isTrue();
      return task.state() == state;
    });
  }

  private static void waitUntil(BooleanSupplier condition) {
    long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
    while (!condition.getAsBoolean()) {
      assertThat(System.nanoTime()).as("waited too long").isLessThan(deadline);
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  private void write(String path, String content) {
    try {
      Path file = repository.resolve(path);
      Files.createDirectories(file.getParent());
      Files.writeString(file, content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
