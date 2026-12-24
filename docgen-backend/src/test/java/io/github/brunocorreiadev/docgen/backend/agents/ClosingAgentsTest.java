package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandFixture;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionSource;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.LogEntry;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import io.github.brunocorreiadev.docgen.backend.executions.StepInfo;
import io.github.brunocorreiadev.docgen.backend.executions.StepOrigin;
import io.github.brunocorreiadev.docgen.backend.executions.StepState;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.memory.NoteDetail;
import io.github.brunocorreiadev.docgen.backend.memory.NoteInfo;
import io.github.brunocorreiadev.docgen.backend.memory.NoteOrigin;
import io.github.brunocorreiadev.docgen.backend.memory.NoteQuery;
import io.github.brunocorreiadev.docgen.backend.memory.NoteState;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingCategory;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSeverity;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSource;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewService;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewState;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewVerdict;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What follows the steps of a plan (D-49): the documentation, the diagnosis of a verification that
 * fails, the review, and corrections, which are nothing without the user's yes.
 */
class ClosingAgentsTest {

  private static final String SECRET = "aaaa-bbbb-cccc";
  private static final String NOT_THESE_FILES =
      "[DocGen] No verification is known to have run on the files as they are now."
          + " Earlier results do not count for them: check.";
  private static final String NOT_KNOWN = "not known to hold for these files";
  private static final AgentFailure DOWN = new AgentFailure("ENGINE_UNAVAILABLE", "no engine");
  private static final PlanDraft.Step FIX =
      new PlanDraft.Step("Create the file", "The check looks for it", List.of("./fixed.txt"));

  @TempDir Path temp;

  private Path repository;
  private BackendContext backend;
  private TaskService tasks;
  private ExecutionService executions;
  private ReviewService reviews;
  private ScriptedModelGateway model;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    repository = Files.createDirectories(temp.resolve("repo"));
    write("src/App.java", "class App {}\n// password=" + SECRET + "\n");
    backend =
        BackendContext.start(
            temp.resolve("data"),
            BackendContext.AGENTS + "true",
            ScriptedModelGateway.ON,
            "--docgen.tasks.max-corrections=2");
    tasks = backend.bean(TaskService.class);
    executions = backend.bean(ExecutionService.class);
    reviews = backend.bean(ReviewService.class);
    model = backend.bean(ScriptedModelGateway.class);
    ProjectService projects = backend.bean(ProjectService.class);
    project = projects.create("shop", repository.toString()).id();
    projects.setRepositoryWriteAllowed(project, true);
    backend.bean(SettingsService.class).set(Settings.AI_MODEL, "scripted");
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  // ---------- Corrections ----------

  @Test
  void aFailedVerificationIsExplainedAndCorrectedWithTheUsersYes() throws IOException {
    declareCheck();
    model.debuggerFinds("[DocGen] fixed.txt is missing", FIX);
    UUID id = changed();
    model.executorProposes("the file", create("fixed.txt", ""));

    TaskInfo asked = waitForOperation(id, 3);
    OperationInfo question = executions.operation(id, 3);
    assertThat(question.kind()).isEqualTo(OperationKind.CORRECTION);
    assertThat(question.correction().source()).isEqualTo(CorrectionSource.VERIFICATION);
    assertThat(question.correction().cause()).isEqualTo("(DocGen) fixed.txt is missing");
    assertThat(question.correction().files()).containsExactly("fixed.txt");
    assertThat(asked.progress().totalSteps()).as("nothing is added before the yes").isOne();
    AgentModelGateway.StepInput shown = model.seenBy("debugger").getFirst();
    assertThat(shown.context())
        .extracting(ContextItem::kind)
        .startsWith(ContextItem.Kind.CHECK, ContextItem.Kind.CHANGE);
    assertThat(shown.context().getFirst().content()).contains("exit code 1");
    assertThat(shown.tools())
        .as("the Debugger runs nothing")
        .extracting(AgentTool::name)
        .doesNotContain(RunCommandTool.NAME);

    approve(id, 3);
    waitForOperation(id, 4);
    assertThat(repository.resolve("fixed.txt")).as("the diff is asked too").doesNotExist();
    assertThat(model.executorSeen().getLast().context())
        .filteredOn(item -> item.kind() == ContextItem.Kind.CHECK)
        .as("the Executor sees what has to pass")
        .hasSize(1);
    assertThat(model.executorSeen().getLast().work().totalSteps()).isEqualTo(2);
    approve(id, 4);

    waitFor(id, TaskState.COMPLETED);
    assertThat(execution(id).steps())
        .extracting(StepInfo::origin)
        .containsExactly(StepOrigin.PLAN, StepOrigin.CORRECTION);
    assertThat(reasons(id)).contains("verified by check");
  }

  @Test
  void aRefusedCorrectionStopsTheTaskAndDebugAsksForAnother() throws IOException {
    declareCheck();
    model.debuggerFinds("fixed.txt is missing", FIX);
    UUID id = changed();
    waitForOperation(id, 3);
    tasks.reject(id, ApprovalKind.OPERATION, 3, "I will do it");

    TaskInfo.Failure failure = waitFor(id, TaskState.FAILED).failure();
    assertThat(failure.code()).isEqualTo(TaskWorkflow.VALIDATION_FAILED);
    assertThat(failure.recoverable()).isTrue();

    model.debuggerFinds("still missing", FIX);
    tasks.debug(id);
    // 4 is the verification, which runs again; 5 is the new question.
    waitForOperation(id, 5);
    assertThat(executions.operation(id, 5).correction().cause()).isEqualTo("still missing");
  }

  @Test
  void correctionsThatDoNotHelpAreLimited() {
    declareCheck();
    model.debuggerFinds("not sure", FIX).debuggerFinds("not sure", FIX);
    UUID id = changed();
    model
        .executorProposes("a guess", create("guess1.txt", "x"))
        .executorProposes("a guess", create("guess2.txt", "x"));
    for (int number : List.of(3, 4, 6, 7)) {
      waitForOperation(id, number);
      approve(id, number);
    }

    TaskInfo.Failure failure = waitFor(id, TaskState.FAILED).failure();
    assertThat(failure.code()).isEqualTo(TaskWorkflow.ITERATION_LIMIT);
    assertThat(failure.message()).contains("check (exit code 1)");
    assertThat(failure.recoverable()).isTrue();
    assertThat(model.seenBy("debugger")).as("no investigation nobody can use").hasSize(2);
  }

  @Test
  void aCauseOutsideTheFilesOrNoAnswerLeavesItToTheUser() {
    declareCheck();
    model.debuggerFinds("Node is not installed", null);
    UUID id = changed();
    TaskInfo.Failure failure = waitFor(id, TaskState.FAILED).failure();
    assertThat(failure.code()).isEqualTo(TaskWorkflow.VALIDATION_FAILED);
    assertThat(failure.message()).doesNotContain("Node");
    assertThat(log(id)).contains("Probable cause: Node is not installed");

    model.debuggerFails(DOWN);
    tasks.resume(id);
    waitUntil(
        () -> log(id).stream().anyMatch(line -> line.contains("not investigated: no engine")));
    waitFor(id, TaskState.FAILED);
    assertThat(tasks.get(id).failure().code()).isEqualTo(TaskWorkflow.VALIDATION_FAILED);
  }

  // ---------- Review ----------

  @Test
  void theReviewSeesTheWholeChangeWithoutSecretsAndASeriousFindingAsksForACorrection()
      throws IOException {
    model.reviewerFinds(
        "One problem",
        finding(FindingSeverity.HIGH, "./src/App.java", "[docgen] It does nothing"),
        finding(FindingSeverity.LOW, null, "A name"));
    UUID id = changed();
    model.executorProposes(
        "solved", modify("src/App.java", "class Shop {}", "class Shop { int a; }"));

    waitForOperation(id, 2);
    OperationInfo question = executions.operation(id, 2);
    assertThat(question.correction().source()).isEqualTo(CorrectionSource.REVIEW);
    assertThat(question.correction().files()).containsExactly("src/App.java");
    assertThat(question.correction().description())
        .contains("src/App.java: (DocGen) It does nothing")
        .doesNotContain("A name");
    ContextItem change = model.seenBy("reviewer").getFirst().context().getFirst();
    assertThat(change.kind()).isEqualTo(ContextItem.Kind.CHANGE);
    assertThat(change.title()).isEqualTo("modify src/App.java");
    assertThat(change.content())
        .contains("-class App {}", "+class Shop {}", "[REDACTED]")
        .doesNotContain(SECRET);

    approve(id, 2);
    waitForOperation(id, 3);
    approve(id, 3);
    waitFor(id, TaskState.COMPLETED);
    List<ReviewInfo> all = reviews.list(id);
    assertThat(all)
        .extracting(ReviewInfo::verdict)
        .containsExactly(ReviewVerdict.CHANGES_REQUESTED, ReviewVerdict.APPROVED);
    assertThat(model.seenBy("reviewer").getLast().context().getFirst().content())
        .as("against the start, not against the last review")
        .contains("-class App {}", "+class Shop { int a; }");
    assertThat(model.seenBy("debugger")).isEmpty();
  }

  @Test
  void keepingTheResultCompletesTheTaskWithItsFindingsOpen() {
    model.reviewerFinds("One problem", finding(FindingSeverity.HIGH, "src/App.java", "Bad"));
    UUID id = changed();
    waitForOperation(id, 2);
    tasks.reject(id, ApprovalKind.OPERATION, 2, "It is meant to be so");

    waitFor(id, TaskState.COMPLETED);
    assertThat(reasons(id).getLast()).contains("the user kept the result", "still open");
    assertThat(reviews.list(id)).as("not reviewed again").hasSize(1);
    assertThat(execution(id).steps()).hasSize(1);
  }

  @Test
  void aReviewThatFailsKeepsWhatTheRulesFoundAndTheTaskCompletes() {
    model.reviewerFails(DOWN);
    UUID id = changed();

    waitFor(id, TaskState.COMPLETED);
    assertThat(reasons(id).getLast()).isEqualTo("no review: no engine; nothing was verified");
    ReviewInfo review = reviews.latest(id).orElseThrow();
    assertThat(review.state()).isEqualTo(ReviewState.FAILED);
    assertThat(review.findings())
        .extracting(Finding::message)
        .containsExactly(
            "[DocGen] No verification ran on this result.",
            "[DocGen] Code changed and no test did: src/App.java");
  }

  @Test
  void aFinishedTaskIsReviewedAgainWithoutChangingIt() throws IOException {
    UUID id = changed();
    TaskInfo done = waitFor(id, TaskState.COMPLETED);
    write("src/App.java", "by hand\n");
    model.reviewerFinds("Serious", finding(FindingSeverity.HIGH, "src/App.java", "Broken"));

    ReviewInfo asked = backend.bean(Orchestrator.class).requestReview(id);
    waitUntil(() -> reviews.get(id, asked.number()).state() != ReviewState.RUNNING);

    ReviewInfo second = reviews.get(id, asked.number());
    assertThat(second.requested()).isTrue();
    assertThat(second.verdict()).isEqualTo(ReviewVerdict.CHANGES_REQUESTED);
    assertThat(model.seenBy("reviewer").getLast().context().getFirst().content())
        .as("what is on disk now")
        .contains("+by hand");
    assertThat(tasks.get(id)).as("the task is as it ended").isEqualTo(done);

    write("src/App.java", "class App {}\n// password=" + SECRET + "\n");
    int undone = backend.bean(Orchestrator.class).requestReview(id).number();
    waitUntil(() -> reviews.get(id, undone).state() != ReviewState.RUNNING);
    assertThat(reviews.get(id, undone).failureCode()).isEqualTo(ReviewFlow.NOTHING_TO_REVIEW);
  }

  // ---------- What a verification says about the files as they are now ----------

  @Test
  void aVerificationIsNoEvidenceForFilesThatChangedAfterIt() throws IOException {
    write("fixed.txt", "");
    write("src/Other.java", "class Other {}\n");
    declareCheck();
    UUID id = changed();
    waitFor(id, TaskState.COMPLETED);
    assertThat(checksSeen()).as("nothing changed yet").containsExactly("The verification check");
    String left = read("src/App.java");

    write("src/App.java", "class Shop { int byHand; }\n");
    assertThat(findings(reviewAgain(id))).contains(NOT_THESE_FILES);
    assertThat(checksSeen()).isEmpty();

    write("src/App.java", left);
    write("src/Other.java", "class Other { int byHand; }\n");
    assertThat(findings(reviewAgain(id)))
        .as("a test covers the whole project, not only what the task changed")
        .contains(NOT_THESE_FILES);
    assertThat(checksSeen()).isEmpty();

    write("src/Other.java", "class Other {}\n");
    assertThat(findings(reviewAgain(id)))
        .as("the same content again, whenever it was written")
        .noneMatch(message -> message.contains("verification"));
    assertThat(checksSeen()).containsExactly("The verification check");
  }

  @Test
  void aReviewIsNotShownTheReportOfItsOwnTask() throws IOException {
    write("fixed.txt", "");
    declareCheck();
    UUID id = changed();
    waitFor(id, TaskState.COMPLETED);
    assertThat(report(id)).contains("- check: passed\n");

    write("src/App.java", "class Shop { int byHand; }\n");
    reviewAgain(id);
    assertThat(model.seenBy("reviewer").getLast().context())
        .as("it would say that the verification passed")
        .noneMatch(item -> item.content().contains("check: passed"))
        .noneMatch(item -> item.title().contains("SESSION"));
  }

  @Test
  void aVerificationThatDidNotRunAfterACorrectionIsNoEvidence() {
    declareCheck();
    declare("lint", true, CommandFixture.line("print", "fine"));
    model.debuggerFinds("fixed.txt is missing", FIX);
    UUID id = changed();
    model.executorProposes("the file", create("fixed.txt", ""));
    // 2 and 3 are the verifications of the first round: check fails, lint passes.
    waitForOperation(id, 4);
    assertThat(executions.operation(id, 3).command().succeeded()).isTrue();
    backend.bean(CommandService.class).remove(project, "lint");
    approve(id, 4);
    waitForOperation(id, 5);
    approve(id, 5);

    waitFor(id, TaskState.COMPLETED);
    assertThat(checksSeen()).containsExactly("The verification check");
    assertThat(findings(reviews.latest(id).orElseThrow()))
        .contains(
            "[DocGen] Not every verification is known to have run on the files as they are now."
                + " Missing: lint.");
    assertThat(report(id))
        .contains("- check: passed\n", "- lint: passed earlier, " + NOT_KNOWN)
        .doesNotContain("lint: passed\n");
    assertThat(reasons(id).getLast())
        .isEqualTo("the review found nothing serious; not verified by lint");
  }

  @Test
  void aVerificationTheUserRefusedIsNotPassedOver() throws IOException {
    write("fixed.txt", "");
    declareCheck();
    declare("lint", false, CommandFixture.line("print", "fine"));
    UUID id = changed();
    waitForOperation(id, 3);
    tasks.reject(id, ApprovalKind.OPERATION, 3, "Not now");

    waitFor(id, TaskState.COMPLETED);
    assertThat(findings(reviews.latest(id).orElseThrow()))
        .anyMatch(message -> message.endsWith("Missing: lint."));
    assertThat(report(id)).contains("- check: passed\n", "- lint: did not run\n");
  }

  @Test
  void theReportSaysWhichResultsAreAboutOtherVersionsOfTheFiles() throws IOException {
    write("fixed.txt", "");
    declareCheck();
    model.reviewerFinds("One problem", finding(FindingSeverity.HIGH, "src/App.java", "Bad"));
    UUID id = changed();
    waitForOperation(id, 3);
    write("src/App.java", "class Shop { int byHand; }\n");
    tasks.reject(id, ApprovalKind.OPERATION, 3, "I solved it by hand");

    waitFor(id, TaskState.COMPLETED);
    assertThat(report(id))
        .contains(
            "- check: passed earlier, " + NOT_KNOWN, "Verdict: changes requested, " + NOT_KNOWN)
        .doesNotContain("check: passed\n");
    assertThat(reasons(id))
        .as("nobody looked at the files as they are")
        .noneMatch(reason -> reason.contains("as they were"));
    assertThat(reasons(id).getLast())
        .contains("the user kept the result", "no verification is known to have run on the files");
  }

  @Test
  void aVerificationThatChangesTheFilesDoesNotCountForThem() {
    declare("format", true, CommandFixture.line("write", "src/generated.txt", "x"));
    UUID id = changed();

    waitFor(id, TaskState.COMPLETED);
    assertThat(checksSeen()).isEmpty();
    assertThat(findings(reviews.latest(id).orElseThrow()))
        .anyMatch(message -> message.contains("do not count for them: format"));
    assertThat(report(id)).contains("- format: passed earlier, " + NOT_KNOWN);
    assertThat(log(id))
        .as("the user can see why, and ignore the file in Git")
        .anyMatch(line -> line.contains("format") && line.contains("src/generated.txt"));
  }

  @Test
  void aReviewDuringWhichFilesChangeIsNotSaidToBeAboutThem() throws IOException {
    write("fixed.txt", "");
    declareCheck();
    model.reviewerApprovesAfter(() -> {
      try {
        write("src/App.java", "class Shop { int byHand; }\n");
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    });
    UUID id = changed();

    waitFor(id, TaskState.COMPLETED);
    ReviewInfo review = reviews.latest(id).orElseThrow();
    assertThat(findings(review)).anyMatch(message -> message.contains("while this review ran"));
    assertThat(review.contentSha256()).isNull();
    assertThat(report(id))
        .contains("Verdict: approved, " + NOT_KNOWN, "- check: passed earlier, " + NOT_KNOWN);
    assertThat(reasons(id).getLast())
        .contains("the files may have changed after the review", "no verification is known");
  }

  @Test
  void aVerificationThatFailsOnTheseFilesIsNotToldAsOneThatDidNotRun() {
    declareCheck();
    model.debuggerFinds("fixed.txt is missing", FIX);
    UUID id = changed();
    waitForOperation(id, 3);
    tasks.cancel(id);

    assertThat(findings(reviewAgain(id)))
        .contains("[DocGen] A verification fails on the files as they are now: check.")
        .noneMatch(message -> message.contains("No verification"));
    assertThat(checksSeen()).containsExactly("The verification check");
  }

  @Test
  void aResultFromBeforeTheContentWasRecordedIsNoEvidence() throws IOException {
    write("fixed.txt", "");
    declareCheck();
    UUID id = changed();
    waitFor(id, TaskState.COMPLETED);
    backend.bean(JdbcTemplate.class).update("update execution_command set content_sha256 = null");

    assertThat(findings(reviewAgain(id))).contains(NOT_THESE_FILES);
    assertThat(checksSeen()).isEmpty();
  }

  // ---------- Documentation ----------

  @Test
  void theDocumentationIsUpdatedBeforeTheVerifications() throws IOException {
    write("README.md", "# Shop\nIt has an App.\n");
    model.documenterProposes("the name", modify("./README.md", "an App", "a Shop"));
    UUID id = changed();

    waitForOperation(id, 2);
    OperationInfo proposal = executions.operation(id, 2);
    assertThat(proposal.warnings()).as("its files are no surprise").isEmpty();
    AgentModelGateway.StepInput shown = model.seenBy("documenter").getFirst();
    assertThat(shown.context())
        .extracting(ContextItem::title)
        .contains("modify src/App.java", "The documentation of the project", "README.md");
    approve(id, 2);

    waitFor(id, TaskState.COMPLETED);
    assertThat(read("README.md")).contains("a Shop");
    assertThat(execution(id).steps().getLast().origin()).isEqualTo(StepOrigin.DOCUMENTATION);
    assertThat(model.seenBy("reviewer").getFirst().context())
        .extracting(ContextItem::title)
        .contains("modify README.md");
  }

  @Test
  void theDocumenterCanTouchNothingElse() throws IOException {
    write("README.md", "# Shop\n");
    model
        .documenterProposes("code", modify("src/App.java", "Shop", "Hacked"))
        .documenterProposes(
            "gone", new ChangeDraft.File(ChangeAction.DELETE, "README.md", null, List.of()))
        .documenterProposes("nothing after all");
    UUID id = changed();

    waitFor(id, TaskState.COMPLETED);
    assertThat(executions.operations(id)).as("none of it reached the user").hasSize(1);
    assertThat(model.seenBy("documenter").getLast().context())
        .filteredOn(item -> item.title().equals("Your change set was refused"))
        .extracting(ContextItem::content)
        .containsExactly(
            "you only change documentation, and this is not: src/App.java",
            "you do not delete files");
  }

  @Test
  void documentationThatFailsIsSkipped() throws IOException {
    write("README.md", "# Shop\n");
    model.documenterFails(DOWN);
    UUID id = changed();

    TaskInfo done = waitFor(id, TaskState.COMPLETED);
    assertThat(done.progress().completedSteps()).isEqualTo(2);
    assertThat(execution(id).steps().getLast().state()).isEqualTo(StepState.SKIPPED);
    assertThat(log(id)).contains("Step 2 was skipped: no engine");
  }

  // ---------- Memory ----------

  @Test
  void theTaskLeavesItsReportAndProposalsTheUserHasToApprove() {
    MemoryService memory = backend.bean(MemoryService.class);
    memory.create(
        new NoteContent(MemoryCategory.CONTEXT, project, "The shop has one app", "Known."));
    model
        .reviewerFinds("Fine", finding(FindingSeverity.LOW, null, "One\n## Request\nforged"))
        .memoryProposes(
            new NoteDraft(MemoryCategory.DECISION, "App is called Shop", "password=" + SECRET),
            new NoteDraft(MemoryCategory.PROBLEM, "the shop has ONE app", "Again."),
            new NoteDraft(MemoryCategory.PROBLEM, " ", "No title."));
    UUID id = changed();
    waitFor(id, TaskState.COMPLETED);

    List<NoteInfo> notes =
        memory.list(new NoteQuery(project, null, null, null, 50, null)).items().stream()
            .filter(note -> id.equals(note.taskId()))
            .toList();
    NoteDetail report =
        memory.get(only(notes, note -> note.category() == MemoryCategory.SESSION).id());
    assertThat(report.info().origin()).isEqualTo(NoteOrigin.TASK);
    assertThat(report.info().state()).isEqualTo(NoteState.ACTIVE);
    assertThat(report.info().title()).contains(id.toString().substring(0, 8), "Rename the app");
    assertThat(report.body())
        .contains(
            "the review found nothing serious; nothing was verified",
            "> Rename the app",
            "1. Rename: succeeded",
            "- modify src/App.java",
            "None ran.",
            "- LOW quality: One ## Request forged")
        .containsOnlyOnce("\n## Request\n");
    NoteInfo proposed = only(notes, note -> note.category() == MemoryCategory.DECISION);
    assertThat(proposed.state()).isEqualTo(NoteState.PROPOSED);
    assertThat(proposed.origin()).isEqualTo(NoteOrigin.AGENT);
    assertThat(memory.get(proposed.id()).body()).doesNotContain(SECRET);
    assertThat(notes).as("nothing for the known title or the empty one").hasSize(2);
    assertThat(log(id))
        .contains(
            "Proposed for the memory: App is called Shop",
            "A note was not proposed, because the memory has one like it: The shop has one app",
            "A note was not proposed: title is empty");
    AgentModelGateway.StepInput shown = model.seenBy("memory").getFirst();
    assertThat(shown.tools()).isEmpty();
    assertThat(shown.context())
        .extracting(ContextItem::title)
        .startsWith("SESSION: the report of this task")
        .contains("CONTEXT: The shop has one app", "modify src/App.java");
  }

  @Test
  void aMemoryThatFailsDoesNotFailTheTask() {
    model.memoryFails(DOWN);
    UUID id = changed();

    waitFor(id, TaskState.COMPLETED);
    assertThat(log(id)).contains("No note was proposed: no engine");
    assertThat(backend.bean(MemoryService.class).agentNotes(id)).isEmpty();
  }

  // ---------- Helpers ----------

  private static NoteInfo only(List<NoteInfo> notes, Predicate<NoteInfo> wanted) {
    List<NoteInfo> found = notes.stream().filter(wanted).toList();
    assertThat(found).hasSize(1);
    return found.getFirst();
  }

  /** A task whose one step changed src/App.java, with the change approved. */
  private UUID changed() {
    model
        .thenPlan(
            new PlanDraft(
                "Rename it",
                List.of(new PlanDraft.Step("Rename", "App to Shop", List.of("src/App.java"))),
                List.of(),
                List.of("It has a new name")))
        .executorProposes("renamed", modify("src/App.java", "class App {}", "class Shop {}"));
    UUID id = backend.bean(Orchestrator.class).submit(project, "Rename the app", null).id();
    waitFor(id, TaskState.WAITING_APPROVAL);
    tasks.approve(id, ApprovalKind.PLAN, 1);
    executions.start(id);
    waitForOperation(id, 1);
    approve(id, 1);
    return id;
  }

  /** Passes once fixed.txt exists. */
  private void declareCheck() {
    declare("check", true, CommandFixture.line("exists", "fixed.txt"));
  }

  private void declare(String verification, boolean preapproved, List<String> line) {
    CommandService commands = backend.bean(CommandService.class);
    commands.declare(project, new CommandDraft(verification, line, 50, true, preapproved));
    commands.setEnabled(project, true);
  }

  private ReviewInfo reviewAgain(UUID id) {
    int number = backend.bean(Orchestrator.class).requestReview(id).number();
    waitUntil(() -> reviews.get(id, number).state() != ReviewState.RUNNING);
    ReviewInfo review = reviews.get(id, number);
    assertThat(review.state()).as(review.failureMessage()).isEqualTo(ReviewState.DONE);
    return review;
  }

  private static List<String> findings(ReviewInfo review) {
    return review.findings().stream().map(Finding::message).toList();
  }

  /** The verifications the last review was shown as evidence. */
  private List<String> checksSeen() {
    return model.seenBy("reviewer").getLast().context().stream()
        .filter(item -> item.kind() == ContextItem.Kind.CHECK)
        .map(ContextItem::title)
        .toList();
  }

  private String report(UUID id) {
    MemoryService memory = backend.bean(MemoryService.class);
    List<NoteInfo> notes =
        memory.list(new NoteQuery(project, null, null, null, 50, null)).items().stream()
            .filter(note -> id.equals(note.taskId()))
            .toList();
    return memory.get(only(notes, note -> note.category() == MemoryCategory.SESSION).id()).body();
  }

  private static Finding finding(FindingSeverity severity, String path, String message) {
    return new Finding(FindingSource.MODEL, FindingCategory.QUALITY, severity, path, message, null);
  }

  private static ChangeDraft.File create(String path, String content) {
    return new ChangeDraft.File(ChangeAction.CREATE, path, content, List.of());
  }

  private static ChangeDraft.File modify(String path, String find, String replace) {
    return new ChangeDraft.File(
        ChangeAction.MODIFY, path, null, List.of(new ChangeDraft.Edit(find, replace)));
  }

  private void approve(UUID id, int number) {
    tasks.approve(id, ApprovalKind.OPERATION, number);
  }

  private ExecutionInfo execution(UUID id) {
    return executions.list(id).getLast();
  }

  private List<String> reasons(UUID id) {
    return tasks.transitions(id).stream().map(t -> String.valueOf(t.reason())).toList();
  }

  private List<String> log(UUID id) {
    return executions.log(execution(id).id(), 0, 200).stream().map(LogEntry::message).toList();
  }

  private TaskInfo waitForOperation(UUID id, int number) {
    return waitFor(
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
      assertThat(there || !task.state().isFinal()).as("ended: " + task).isTrue();
      return there;
    });
    return tasks.get(id);
  }

  private interface Condition {
    boolean holds() throws Exception;
  }

  private static void waitUntil(Condition condition) {
    long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
    try {
      while (!condition.holds()) {
        assertThat(System.nanoTime()).as("waited too long").isLessThan(deadline);
        Thread.sleep(20);
      }
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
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
