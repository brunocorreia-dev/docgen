package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangePreparer;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeSetRunner;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionSource;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingCategory;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSeverity;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSource;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewWorkflow;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen review}, {@code docgen debug} and the correction they lead to. The agents are
 * played by the test; {@code AgentWorkTest} runs the real ones.
 */
@Timeout(120)
class ReviewCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static ExecutionWorkflow executor;
  private static ReviewWorkflow reviews;
  private static AgentsByHand agents;
  private static int projects;

  @TempDir Path workspace;
  private Path repository;
  private ProjectInfo project;
  private UUID task;
  private String id;

  @BeforeAll
  static void openCore() {
    core = InProcessCore.open(dataDirectory);
    tasks = core.service(TaskService.class);
    workflow = core.service(TaskWorkflow.class);
    executor = core.service(ExecutionWorkflow.class);
    reviews = core.service(ReviewWorkflow.class);
    agents = new AgentsByHand(core);
    core.service(SettingsService.class).set(Settings.AI_MODEL, "test-model");
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  /** A task whose only step is done: what comes next is up to each test. */
  @BeforeEach
  void executedPlan() throws Exception {
    repository = Files.createDirectories(workspace.resolve("shop-" + projects++));
    Files.writeString(repository.resolve("Makefile"), "all:\n\techo one\n");
    ProjectService service = core.service(ProjectService.class);
    UUID projectId = service.create(null, repository.toString()).id();
    project = service.setRepositoryWriteAllowed(projectId, true);
    task = tasks.create(projectId, "Say two").id();
    id = task.toString().substring(0, 8);
    agents.plan(
        task,
        new PlanDraft(
            "Say two",
            List.of(new PlanDraft.Step("Change the target", "Say two", List.of("Makefile"))),
            List.of(),
            List.of()));
    tasks.approve(task, ApprovalKind.PLAN, 1);
    core.service(ExecutionService.class).start(task);
    executor.startStep(task, 1);
    ChangeDraft.Edit edit = new ChangeDraft.Edit("echo one", "echo two");
    ChangeDraft.File file =
        new ChangeDraft.File(ChangeAction.MODIFY, "Makefile", null, List.of(edit));
    executor.propose(
        task,
        1,
        core.service(ChangePreparer.class)
            .prepare(project, List.of("Makefile"), new ChangeDraft("Says two", List.of(file))));
    executor.ask(task, 1);
    tasks.approve(task, ApprovalKind.OPERATION, 1);
    core.service(ChangeSetRunner.class).run(project, task, 1);
    executor.finishStep(task, 1);
    executor.nextVerification(task, List.of());
    workflow.advance(task, TaskState.VALIDATING, "every step is done");
  }

  private CliRunner cli() {
    return new CliRunner(repository).sharedCore(core).env("NO_COLOR", "1");
  }

  private void complete() {
    workflow.advance(task, TaskState.REVIEWING, "nothing to verify");
    workflow.advance(task, TaskState.COMPLETED, "the review found nothing serious");
  }

  private ExecutionInfo execution() {
    return core.service(ExecutionService.class).list(task).getLast();
  }

  private void reviewed(Finding... findings) {
    ReviewInfo review = reviews.begin(task, execution().id(), "test-model", false);
    reviews.finish(review.id(), "Says two instead of one", List.of(findings), null);
  }

  private static Finding finding(FindingSource source, FindingSeverity severity, String message) {
    return new Finding(
        source, FindingCategory.QUALITY, severity, "Makefile", message, "Quote \u001b[31mit");
  }

  /** The Reviewer in the background, for whoever asks. */
  private CompletableFuture<Void> answer(boolean works) {
    return CompletableFuture.runAsync(() -> {
      Optional<ReviewInfo> asked = reviews.requested(task);
      while (asked.isEmpty()) {
        AgentsByHand.pause();
        asked = reviews.requested(task);
      }
      if (works) {
        reviews.finish(asked.get().id(), "Looked at again", List.of(), null);
      } else {
        reviews.fail(asked.get().id(), "PROVIDER_UNAVAILABLE", "Ollama did not answer", List.of());
      }
    });
  }

  /** Someone at a terminal, with an answer for each question in turn. */
  private static final class Person implements Prompter {
    private final List<String> answers;
    private final List<String> questions = new ArrayList<>();

    Person(String... answers) {
      this.answers = new ArrayList<>(List.of(answers));
    }

    @Override
    public boolean confirm(String question) {
      return read(question).equals("y");
    }

    @Override
    public String read(String question) {
      questions.add(question);
      return answers.removeFirst();
    }
  }

  @Test
  void showsTheLatestReviewWithoutAskingForAnother() {
    reviewed(
        finding(FindingSource.DOCGEN, FindingSeverity.LOW, "[DocGen] No test changed"),
        finding(FindingSource.MODEL, FindingSeverity.HIGH, "The target is not quoted"));
    complete();

    Result result = cli().run("review", id);

    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(result.out())
        .containsSubsequence(
            "Review 1 of task " + id + ", by test-model",
            "It asks for changes.",
            "Says two instead of one",
            "HIGH QUALITY Makefile",
            "The target is not quoted",
            "Suggestion: Quote",
            "LOW QUALITY Makefile (a rule of DocGen)",
            "[DocGen] No test changed")
        .as("a model's text does not drive the terminal")
        .doesNotContain("\u001b");
    JsonNode json = JSON.readTree(cli().run("review", id, "--output", "json").out());
    assertThat(json.get("verdict").asString()).isEqualTo("CHANGES_REQUESTED");
    assertThat(json.get("findings")).hasSize(2);
  }

  @Test
  void asksForAReviewAndWaitsForIt() {
    reviewed();
    complete();
    CompletableFuture<Void> work = answer(true);

    Result again = cli().run("review", id, "--again");

    work.join();
    assertThat(again.exitCode()).as(again.err()).isZero();
    assertThat(again.out())
        .contains("Review 2 of task " + id, "Nothing serious was found", "Looked at again");
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.COMPLETED);
  }

  @Test
  void theReportTellsTheTaskFromTheRequestToTheReview() throws Exception {
    reviewed(finding(FindingSource.MODEL, FindingSeverity.LOW, "A | in the text"));
    complete();
    Path file = workspace.resolve("task.md");

    Result text = cli().run("task", "report", id, "--export", file.toString());
    JsonNode found = JSON.readTree(cli().run("task", "report", id, "-o", "json").out());

    assertThat(text.exitCode()).as(text.err()).isZero();
    assertThat(text.out())
        .contains("# Task " + id, "| State | COMPLETED |", "> Say two")
        .contains("## Plan, version 1", "| 1 | Change the target. Say two | Makefile |")
        .contains("## Execution 1, of the plan version 1: ")
        .contains("| 1 | 1 | DONE | modify Makefile (+1 -1) |")
        .contains("## Review 1, by test-model: APPROVED", "A \\| in the text")
        .contains("## History", "| COMPLETED |")
        // The names of the files, and nothing of what is in them.
        .doesNotContain("echo", "\u001b");
    assertThat(file).content().isEqualToNormalizingNewlines(text.out());
    assertThat(text.err()).contains("Written to " + file);
    assertThat(found.at("/task/id").asString()).isEqualTo(task.toString());
    assertThat(found.at("/plan/version").asInt()).isEqualTo(1);
    assertThat(found.at("/operations/0/files/0/path").asString()).isEqualTo("Makefile");
    assertThat(found.at("/reviews/0/verdict").asString()).isEqualTo("APPROVED");
    assertThat(found.at("/history").size()).isGreaterThan(5);

    Result again = cli().run("task", "report", id, "--export", file.toString());

    assertThat(again.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(again.out()).isEmpty();
    assertThat(again.err()).contains("already exists");
  }

  @Test
  void aReviewThatFailsIsNotTakenForAnApproval() {
    complete();
    CompletableFuture<Void> work = answer(false);

    Result result = cli().run("review", id);

    work.join();
    assertThat(result.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    assertThat(result.err())
        .contains("was not reviewed: Ollama did not answer", "docgen review " + id + " --again");
    assertThat(result.out()).isEmpty();
  }

  @Test
  void aTaskThatIsNotOverIsNotReviewedYet() {
    Result result = cli().run("review", id);

    assertThat(result.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(result.err()).contains("it is reviewed at its end");
  }

  private void askCorrection(CorrectionSource source) {
    executor.proposeCorrection(
        task,
        "a verification failed",
        new CorrectionInfo(
            source, "The test wants one", "Say one again", "Undo it", List.of("Makefile")));
  }

  /** Accepting only adds the step; the end of the task shows what waits for the user. */
  @Test
  void anAcceptedCorrectionGoesOnAndTheEndShowsTheReviewAndTheProposals() {
    askCorrection(CorrectionSource.VERIFICATION);
    CompletableFuture<UUID> work =
        agents.when(
            project.id(),
            TaskState.EXECUTING,
            accepted -> {
              executor.settleCorrection(task);
              executor.startStep(task, 2);
              executor.finishStep(task, 2);
              executor.nextVerification(task, List.of());
              workflow.advance(task, TaskState.VALIDATING, "every step is done");
              workflow.advance(task, TaskState.REVIEWING, "nothing to verify");
              reviewed();
              core.service(MemoryService.class)
                  .agentWrite(
                      new NoteContent(
                          MemoryCategory.DECISION, project.id(), "Say one", "Because of the test"),
                      task);
              workflow.advance(task, TaskState.COMPLETED, "the review found nothing serious");
            });
    Person person = new Person("y");

    Result result = cli().terminal(person).run("execute", id);

    work.join();
    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(person.questions).containsExactly("Go on with this correction (operation 2)?");
    assertThat(result.out())
        .containsSubsequence(
            "Operation 2 of task " + id + ": correct what made a verification fail",
            "What is wrong, as the model sees it",
            "The test wants one",
            "The step it would add",
            "Say one again",
            "Yes changes no file",
            "No stops the task as FAILED",
            "is COMPLETED",
            "add a step: Say one again",
            "Review 1 of task " + id,
            "Nothing serious was found",
            "Proposed for the project's memory",
            "DECISION  Say one",
            "docgen memory approve");
    assertThat(result.err()).contains("Step 2 added: Say one again");
  }

  @Test
  void aCorrectionOfTheReviewSaysThatNoKeepsTheResult() {
    askCorrection(CorrectionSource.REVIEW);

    Result shown = cli().run("operation", "show", id, "2");

    assertThat(shown.out())
        .contains("correct what the review found", "No keeps the result as it is", "Approve: ");
    assertThat(cli().run("operation", "list", id).out()).contains("add a step: Say one again");
  }

  @Test
  void debugGoesBackToATaskWhoseVerificationsFailed() {
    workflow.fail(task, TaskWorkflow.ITERATION_LIMIT, "test still fails", true, Actor.AGENT);
    assertThat(cli().run("task", "show", id).out())
        .contains("Next: docgen task resume " + id, "or docgen debug " + id);
    CompletableFuture<UUID> work =
        agents.when(
            project.id(),
            TaskState.EXECUTING,
            resumed ->
                workflow.fail(
                    task, TaskWorkflow.VALIDATION_FAILED, "test failed", true, Actor.AGENT));

    Result result = cli().run("debug", id);

    work.join();
    assertThat(result.exitCode()).isEqualTo(ExitCodes.FAILURE);
    assertThat(result.err())
        .contains("test failed", "docgen task resume " + id, "docgen debug " + id);
  }

  @Test
  void debugRefusesATaskWithNothingToInvestigate() {
    complete();

    Result result = cli().run("debug", id, "--output", "json");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(result.err()).contains("INVALID_STATE", "no verification failed");
  }
}
