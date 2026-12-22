package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangePreparer;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeSetRunner;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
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
 * {@code docgen execute} and {@code docgen operation}: what is shown before anything is written,
 * and who may answer. The Executor is played by the test; {@code AgentWorkTest} runs the real one.
 */
@Timeout(120)
class ExecuteCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static ExecutionWorkflow executor;
  private static ExecutionService executions;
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
    executions = core.service(ExecutionService.class);
    agents = new AgentsByHand(core);
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  @BeforeEach
  void approvedPlan() throws Exception {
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
  }

  private CliRunner cli() {
    return new CliRunner(repository).sharedCore(core).env("NO_COLOR", "1");
  }

  private String makefile() throws Exception {
    return Files.readString(repository.resolve("Makefile"));
  }

  /** The Executor's proposal for the only step: one line of the Makefile changes. */
  private void propose(String word) {
    executor.startStep(task, 1);
    ChangeDraft.Edit edit = new ChangeDraft.Edit("echo one", "echo " + word);
    executor.propose(
        task,
        1,
        core.service(ChangePreparer.class)
            .prepare(
                project,
                List.of("README.md"),
                new ChangeDraft(
                    "Says " + word,
                    List.of(
                        new ChangeDraft.File(
                            ChangeAction.MODIFY, "Makefile", null, List.of(edit))))));
    executor.ask(task, executions.operations(task).getLast().number());
  }

  private void finish(int approved) {
    core.service(ChangeSetRunner.class).run(project, task, approved);
    executor.finishStep(task, 1);
    workflow.advance(task, TaskState.VALIDATING, "every step of the plan is done");
    workflow.advance(task, TaskState.REVIEWING, "no verification ran");
    workflow.advance(task, TaskState.COMPLETED, "no automatic review");
  }

  /** The Executor in the background: proposes, and carries on after each decision. */
  private CompletableFuture<Void> work() {
    return CompletableFuture.runAsync(() -> {
      agents.when(project.id(), TaskState.EXECUTING, started -> propose("two")).join();
      agents
          .when(
              project.id(),
              TaskState.EXECUTING,
              decided -> {
                if (executions.operation(task, 1).status() == OperationStatus.APPROVED) {
                  finish(1);
                  return;
                }
                propose("three");
                agents.when(project.id(), TaskState.EXECUTING, again -> finish(2)).join();
              })
          .join();
    });
  }

  /** Someone at a terminal, with an answer for each question in turn. */
  private static class Person implements Prompter {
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
  void showsTheDiffAndWritesOnlyAfterAYes() throws Exception {
    CompletableFuture<Void> work = work();
    String[] before = new String[1];
    Person person =
        new Person("y") {
          @Override
          public boolean confirm(String question) {
            try {
              before[0] = makefile();
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
            return super.confirm(question);
          }
        };

    Result result = cli().terminal(person).run("execute", id);

    work.join();
    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(before[0]).as("nothing was written before the answer").contains("echo one");
    assertThat(makefile()).isEqualTo("all:\n\techo two\n");
    assertThat(person.questions).containsExactly("Write 1 file as shown (operation 1)?");
    // The terminal's own line endings, which are \r\n on Windows, are not part of the diff.
    assertThat(result.out().replace("\r\n", "\n"))
        .containsSubsequence(
            "Operation 1 of task " + id + ": change 1 file (WAITING_APPROVAL)",
            "What the model says it does",
            "Says two",
            // The step named README.md only, and the model's words do not say so.
            "[DocGen] ",
            "modify Makefile (+1 -1)",
            "@@ -1,2 +1,2 @@\n all:\n-\techo one\n+\techo two\n",
            "Task " + id + " is COMPLETED.",
            "no automatic review",
            "DocGen does not commit them");
    assertThat(result.err())
        .containsSubsequence("Execution 1 of plan version 1 started", "Step 1 started");
  }

  @Test
  void aRejectionWithACommentBringsAnotherProposal() throws Exception {
    CompletableFuture<Void> work = work();
    Person person = new Person("n", "Say three", "y");

    Result result = cli().terminal(person).run("execute", id);

    work.join();
    assertThat(result.exitCode()).as(result.err()).isZero();
    assertThat(makefile()).contains("echo three");
    assertThat(executions.operation(task, 1).comment()).isEqualTo("Say three");
    assertThat(result.out()).containsSubsequence("Says two", "Operation 2 of task", "Says three");
    Result list = cli().run("operation", "list", id);
    assertThat(list.out())
        .containsSubsequence("REJECTED", "modify Makefile (+1 -1)", "DONE", "modify Makefile");
    assertThat(cli().run("operation", "show", id, "1").out())
        .contains("Your comment", "Say three")
        .doesNotContain("Approve:");
  }

  @Test
  void whoSaysNothingDecidesLater() throws Exception {
    CompletableFuture<UUID> work =
        agents.when(project.id(), TaskState.EXECUTING, started -> propose("two"));

    Result result = cli().terminal(new Person("n", "")).run("execute", id);

    work.join();
    assertThat(result.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.WAITING_APPROVAL);
    assertThat(makefile()).contains("echo one");
    assertThat(cli().run("task", "show", id).out())
        .contains("WAITING_APPROVAL (operation 1)", "docgen execute " + id);
  }

  @Test
  void withoutAPersonNothingIsApprovedNotEvenWithYes() throws Exception {
    CompletableFuture<UUID> work =
        agents.when(project.id(), TaskState.EXECUTING, started -> propose("two"));

    Result first = cli().run("--yes", "execute", id);

    work.join();
    assertThat(first.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    assertThat(first.out()).contains("+\techo two");
    assertThat(first.err())
        .contains("docgen operation show " + id + " 1", "docgen operation approve " + id + " 1");
    // The second run does not start another execution: it stands at the same question.
    Result json = cli().run("--yes", "-o", "json", "execute", id);
    assertThat(json.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    assertThat(JSON.readTree(json.out()).at("/pendingApproval/version").asInt()).isEqualTo(1);
    assertThat(executions.list(task)).hasSize(1);
    assertThat(makefile()).contains("echo one");

    Result wrong = cli().run("-o", "json", "operation", "approve", id, "2");
    assertThat(wrong.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(wrong.err()).contains("APPROVAL_OUTDATED");

    CompletableFuture<UUID> rest =
        agents.when(project.id(), TaskState.EXECUTING, approved -> finish(1));
    Result approved = cli().run("operation", "approve", id, "1");
    rest.join();
    assertThat(approved.exitCode()).as(approved.err()).isZero();
    assertThat(approved.out()).containsSubsequence("Approved operation 1.", "is COMPLETED");
    assertThat(makefile()).contains("echo two");
    JsonNode operation = JSON.readTree(cli().run("operation", "show", id, "1", "-o", "json").out());
    assertThat(operation.at("/diffs/0/diff").asString()).contains("+\techo two");
  }

  @Test
  void aProjectThatDoesNotAllowWritesIsRefusedBeforeAnythingStarts() {
    assertThat(cli().run("project", "deny-writes").out()).contains("not allowed");

    Result refused = cli().run("-o", "json", "execute", id);

    assertThat(refused.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(refused.err()).contains("WRITE_NOT_ALLOWED", "docgen project allow-writes");
    assertThat(tasks.get(task).state()).isEqualTo(TaskState.APPROVED);
    assertThat(executions.list(task)).isEmpty();
    assertThat(cli().run("project", "allow-writes").out()).contains("allowed: every change");
    assertThat(cli().run("project", "inspect").out()).contains("allowed: every change");
  }

  @Test
  void aTaskWithNothingToExecuteSaysWhichCommandItNeeds() {
    UUID other = tasks.create(project.id(), "Another").id();
    String otherId = other.toString().substring(0, 8);
    assertThat(cli().run("execute", otherId).err()).contains("docgen task show " + otherId);
    agents.plan(other, AgentsByHand.oneStep("Expose the health"));
    Result unapproved = cli().run("execute", otherId);
    assertThat(unapproved.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(unapproved.err()).contains("WAITING_APPROVAL (plan v1)", "docgen plan show");
    assertThat(cli().run("operation", "approve", otherId, "1").err())
        .contains("not waiting for a decision on an operation");
    assertThat(cli().run("operation", "list", otherId).out()).contains("No operations");
    assertThat(cli().run("operation", "show", otherId, "1").exitCode())
        .isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(cli().run("operation").exitCode()).isEqualTo(ExitCodes.USAGE);
  }

  /** The files left changed are named, and DocGen's own words are not shown as the user's. */
  @Test
  void aWriteThatCouldNotBeUndoneNamesTheFilesAndTheWayOut() throws Exception {
    CompletableFuture<UUID> work =
        agents.when(
            project.id(),
            TaskState.EXECUTING,
            started -> {
              propose("two");
              agents
                  .when(
                      project.id(),
                      TaskState.EXECUTING,
                      approved ->
                          workflow.fail(
                              approved,
                              "ROLLBACK_INCOMPLETE",
                              "the changes stopped halfway, and 1 file could not be put back:"
                                  + " Makefile",
                              true,
                              Actor.SYSTEM))
                  .join();
            });

    Result failed = cli().terminal(new Person("y")).run("execute", id);

    work.join();
    assertThat(failed.exitCode()).isEqualTo(ExitCodes.FAILURE);
    assertThat(failed.err())
        .contains("could not be put back: Makefile", "docgen task resume " + id, "--replan");

    // The approved operation finds the file changed by somebody else: that is DocGen speaking.
    tasks.resume(task);
    Files.writeString(repository.resolve("Makefile"), "all:\n\techo mine\n");
    core.service(ChangeSetRunner.class).run(project, task, 1);
    assertThat(cli().run("operation", "show", id, "1").out())
        .contains("OUTDATED", "What happened", "Changed since the proposal: Makefile")
        .doesNotContain("Your comment");
  }

  @Test
  void aFailedVerificationFailsTheCommandAndReplanningIsAWayOut() {
    CompletableFuture<UUID> work =
        agents.when(
            project.id(),
            TaskState.EXECUTING,
            started ->
                workflow.fail(
                    started,
                    "VALIDATION_FAILED",
                    "a verification failed: test (exit code 1)",
                    true,
                    Actor.SYSTEM));
    Result failed = cli().run("execute", id);
    work.join();
    assertThat(failed.exitCode()).isEqualTo(ExitCodes.FAILURE);
    assertThat(failed.err())
        .contains("test (exit code 1)", "docgen operation list " + id, "docgen task resume " + id);
    assertThat(cli().run("execute", id).err()).contains("docgen task resume " + id);

    CompletableFuture<UUID> planner =
        agents.when(
            project.id(),
            TaskState.PLANNING,
            again -> agents.plan(again, AgentsByHand.oneStep("Another way")));
    Result replanned = cli().run("task", "resume", id, "--replan");
    planner.join();
    assertThat(replanned.exitCode()).as(replanned.err()).isZero();
    assertThat(replanned.out()).containsSubsequence("now PLANNING", "Plan v2", "Another way");
  }
}
