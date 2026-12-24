package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.agents.AgentTool.ToolFailure;
import io.github.brunocorreiadev.docgen.backend.agents.AgentTool.ToolResult;
import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeSetRunner;
import io.github.brunocorreiadev.docgen.backend.executions.CommandRun;
import io.github.brunocorreiadev.docgen.backend.executions.CommandRunner;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionSource;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow;
import io.github.brunocorreiadev.docgen.backend.executions.FileChange;
import io.github.brunocorreiadev.docgen.backend.executions.LogLevel;
import io.github.brunocorreiadev.docgen.backend.executions.NextMove;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.backend.executions.PreparedChanges;
import io.github.brunocorreiadev.docgen.backend.executions.RollbackIncompleteException;
import io.github.brunocorreiadev.docgen.backend.executions.StepInfo;
import io.github.brunocorreiadev.docgen.backend.executions.StepOrigin;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.knowledge.ArchitectureService;
import io.github.brunocorreiadev.docgen.backend.knowledge.FileKinds;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewVerdict;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The Orchestrator's part of an execution: from an approved plan to its end, one step at a time
 * (D-48). After the steps of the plan come the documentation, the verifications and the review, and
 * a correction, when one of these asks for it and the user accepts it, is one more step (D-49).
 *
 * <p>It keeps nothing in memory between two runs. Each time it asks the records what comes next, so
 * the first run, the one after an approval and the one after a restart are the same code. Whenever
 * the user has to decide, the run ends and the thread is free.
 */
@Component
class ExecutionFlow {

  static final String WRITE_FAILED = "WRITE_FAILED";

  /** A write failed and could not be undone: the message names the files left changed. */
  static final String ROLLBACK_INCOMPLETE = "ROLLBACK_INCOMPLETE";

  private static final Logger log = LoggerFactory.getLogger(ExecutionFlow.class);

  private final TaskService tasks;
  private final TaskWorkflow workflow;
  private final ExecutionService executions;
  private final ExecutionWorkflow records;
  private final ChangeSetRunner writer;
  private final CommandRunner commandRunner;
  private final CommandService commands;
  private final ContextBuilder contexts;
  private final ExecutorAgent executing;
  private final ChangedFiles changed;
  private final ChangeContexts changeContexts;
  private final DebuggerAgent debugging;
  private final DocumenterAgent documenting;
  private final ReviewFlow reviews;
  private final ResultEvidence evidence;
  private final ClosingMemory memory;
  private final ArchitectureService architecture;
  private final Toolbox toolbox;
  private final AgentDesk desk;
  private final AgentDefinition executor;
  private final AgentDefinition debugger;
  private final AgentDefinition documenter;

  ExecutionFlow(
      TaskService tasks,
      TaskWorkflow workflow,
      ExecutionService executions,
      ExecutionWorkflow records,
      ChangeSetRunner writer,
      CommandRunner commandRunner,
      CommandService commands,
      ContextBuilder contexts,
      ExecutorAgent executing,
      ChangedFiles changed,
      ChangeContexts changeContexts,
      DebuggerAgent debugging,
      DocumenterAgent documenting,
      ReviewFlow reviews,
      ResultEvidence evidence,
      ClosingMemory memory,
      ArchitectureService architecture,
      Toolbox toolbox,
      AgentDesk desk,
      AgentDefinition executorDefinition,
      AgentDefinition debuggerDefinition,
      AgentDefinition documenterDefinition) {
    this.tasks = tasks;
    this.workflow = workflow;
    this.executions = executions;
    this.records = records;
    this.writer = writer;
    this.commandRunner = commandRunner;
    this.commands = commands;
    this.contexts = contexts;
    this.executing = executing;
    this.changed = changed;
    this.changeContexts = changeContexts;
    this.debugging = debugging;
    this.documenting = documenting;
    this.reviews = reviews;
    this.evidence = evidence;
    this.memory = memory;
    this.architecture = architecture;
    this.toolbox = toolbox;
    this.desk = desk;
    this.executor = executorDefinition;
    this.debugger = debuggerDefinition;
    this.documenter = documenterDefinition;
  }

  /**
   * Goes on with a task in {@code EXECUTING} until it is over or waits for the user.
   *
   * @param model the task's model, asked for only when an agent has to work
   */
  void run(AgentRun run, TaskInfo task, ProjectInfo project, Supplier<String> model) {
    UUID id = task.id();
    switch (records.settleCorrection(id)) {
      case REFUSED_AFTER_VERIFICATION ->
          throw new AgentFailure(
              TaskWorkflow.VALIDATION_FAILED,
              "a verification failed, and the user did not accept the correction");
      case REFUSED_AFTER_REVIEW -> {
        // DocGen changed nothing since the verifications and the review, so neither runs again.
        // The user may have, while the question was open: the history says what still holds.
        workflow.advance(id, TaskState.VALIDATING, "the user kept the result");
        workflow.advance(
            id,
            TaskState.REVIEWING,
            evidence.about(project, current(id)).verifications().summary());
        complete(
            run,
            task,
            project,
            "the user kept the result, with findings of the review still open",
            model);
        return;
      }
      case ACCEPTED, NONE -> {
        // The execution says what comes next.
      }
    }
    PlanInfo plan = tasks.plan(id);
    if (!stepsDone(run, task, project, plan, model)) {
      return;
    }
    if (documentationIsDue(id, project)) {
      records.addDocumentationStep(
          id,
          "Update the documentation",
          "Bring the documentation up to date with what this execution changed.",
          List.of());
      if (!stepsDone(run, task, project, plan, model)) {
        return;
      }
    }
    verify(run, task, project, plan, model);
  }

  /** Does the steps that are left, the added ones too; false when the task waits for the user. */
  private boolean stepsDone(
      AgentRun run, TaskInfo task, ProjectInfo project, PlanInfo plan, Supplier<String> model) {
    List<StepInfo> steps = current(task.id()).steps();
    int done = tasks.get(task.id()).progress().completedSteps();
    for (StepInfo step : steps) {
      if (step.index() <= done) {
        continue;
      }
      PlanInfo.Step what =
          step.origin() == StepOrigin.PLAN
              ? plan.steps().get(step.index() - 1)
              : new PlanInfo.Step(step.index(), step.title(), step.description(), step.files());
      StepWork work = new StepWork(task, project, plan, what, step.origin(), steps.size(), null);
      if (!finished(run, work, model)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Whether the documentation may no longer be true: the project has some, and this execution
   * changed something else. Asked once, before the first verification (D-49).
   */
  private boolean documentationIsDue(UUID id, ProjectInfo project) {
    ExecutionInfo execution = current(id);
    if (records.verifying(id)
        || execution.steps().stream().anyMatch(step -> step.origin() != StepOrigin.PLAN)) {
      return false;
    }
    return ChangedFiles.written(changed.ofExecution(execution)).stream()
            .flatMap(operation -> operation.files().stream())
            .anyMatch(file -> !FileKinds.isDocumentation(file.path()))
        && architecture.get(project.id(), false).map().documentation().stream()
            .anyMatch(document -> FileKinds.isDocumentation(document.path()));
  }

  /** Whether the step is over; if not, the task waits for the user. */
  private boolean finished(AgentRun run, StepWork work, Supplier<String> model) {
    UUID id = run.taskId();
    int index = work.step().index();
    records.startStep(id, index);
    while (true) {
      run.check();
      NextMove move = records.next(id, index);
      switch (move.kind()) {
        case CARRY_OUT -> carryOut(run, work.project(), move.operation());
        case ASK -> {
          records.ask(id, move.operation());
          return false;
        }
        case WORK -> {
          PreparedChanges changes;
          try {
            changes =
                work.origin() == StepOrigin.DOCUMENTATION
                    ? document(run, work, model)
                    : propose(run, work, model.get());
          } catch (AgentPause e) {
            continue; // The operation that needs the user is recorded: the next move asks.
          } catch (AgentFailure e) {
            if (work.origin() != StepOrigin.DOCUMENTATION) {
              throw e;
            }
            records.skipStep(id, index, e.getMessage());
            return true;
          }
          run.check();
          records.propose(id, index, changes);
        }
        case FINISH -> {
          records.finishStep(id, index);
          return true;
        }
      }
    }
  }

  private PreparedChanges propose(AgentRun run, StepWork work, String model) {
    UUID id = run.taskId();
    List<OperationInfo> before = ofStep(id, work.step().index());
    StepWork answered = work.answering(feedback(before));
    // A correction that a review asked for finds none: every verification passed before it.
    List<OperationInfo> failed =
        work.origin() == StepOrigin.CORRECTION
            ? Verifications.lastFailures(changed.ofExecution(current(id)))
            : List.of();
    List<CommandInfo> allowed = commands.policy(work.project().id()).allowed();
    List<AgentTool> extra =
        allowed.isEmpty()
            ? List.of()
            : List.of(
                new RunCommandTool(
                    allowed,
                    (command, maxTokens) ->
                        command(
                            run, work.project(), work.step().index(), command.name(), maxTokens)));
    return desk.doing(
        id,
        executor,
        "Step " + work.step().index() + ": " + work.step().title(),
        () -> {
          Toolbox.Session tools = toolbox.open(executor, run, work.project(), extra);
          TaskContext context = contexts.forStep(answered, before, failed, this::changesOf, tools);
          return executing.propose(executor, answered, model, context, tools, run);
        });
  }

  /**
   * @throws AgentFailure for every reason that is only about this step, which is then left out
   */
  private PreparedChanges document(AgentRun run, StepWork work, Supplier<String> model) {
    UUID id = run.taskId();
    try {
      String name = model.get();
      List<OperationInfo> before = ofStep(id, work.step().index());
      StepWork answered = work.answering(feedback(before));
      return desk.doing(
          id,
          documenter,
          "Step " + work.step().index() + ": " + work.step().title(),
          () -> {
            Toolbox.Session tools = toolbox.open(documenter, run, work.project());
            TaskContext context =
                changeContexts.forDocumentation(
                    answered,
                    changed.of(current(id), tools.reader()),
                    before,
                    this::changesOf,
                    tools);
            return documenting.propose(documenter, answered, name, context, tools, run);
          });
    } catch (RuntimeException e) {
      throw AgentFailure.of(e);
    }
  }

  private List<FileChange> changesOf(OperationInfo operation) {
    return executions.changes(operation.taskId(), operation.number());
  }

  /** The user's words on the last change set of the step, when they rejected it. */
  private static String feedback(List<OperationInfo> operations) {
    return operations.stream()
        .filter(operation -> operation.kind() == OperationKind.CHANGE_SET)
        .reduce((first, last) -> last)
        .filter(last -> last.status() == OperationStatus.REJECTED)
        .map(last ->
            last.comment() == null || last.comment().isBlank()
                ? "The user rejected it without a comment."
                : last.comment())
        .orElse(null);
  }

  /**
   * One command for the Executor. It runs once per step: asked for again, it answers with what is
   * already known, so a model cannot make the user approve the same thing over and over.
   */
  private ToolResult command(
      AgentRun run, ProjectInfo project, int index, String name, int maxTokens) {
    UUID id = run.taskId();
    // As declared now, not as it was when the step began: a model can work for many minutes, and
    // the user may have withdrawn a pre-approval in the meantime.
    CommandInfo command =
        commands
            .policy(project.id())
            .allowed(name)
            .orElseThrow(() -> new ToolFailure("the command was removed or turned off meanwhile"));
    for (OperationInfo earlier : ofStep(id, index).reversed()) {
      if (earlier.command() == null || !earlier.command().name().equals(command.name())) {
        continue;
      }
      if (earlier.status() == OperationStatus.REJECTED) {
        throw new ToolFailure("the user did not allow this command; go on without it");
      }
      if (hasResult(earlier.command())) {
        return result(earlier.command(), maxTokens);
      }
      break; // Interrupted, or its declaration changed: worth asking again.
    }
    int number = records.proposeCommand(id, index, command);
    if (!command.preapproved()) {
      throw new AgentPause();
    }
    carryOut(run, project, number);
    run.check();
    CommandRun done = executions.operation(id, number).command();
    if (!hasResult(done)) {
      throw new ToolFailure("the command was changed or turned off meanwhile");
    }
    return result(done, maxTokens);
  }

  static boolean hasResult(CommandRun command) {
    return command.outcome() != null && command.outcome() != CommandResult.Outcome.STOPPED;
  }

  private static ToolResult result(CommandRun command, int maxTokens) {
    return new ToolResult(
        ContextBuilder.describe(command, maxTokens), command.name() + ": " + ending(command));
  }

  static String ending(CommandRun command) {
    return switch (command.outcome()) {
      case EXITED -> "exit code " + command.exitCode();
      case TIMED_OUT -> "stopped after its time limit";
      case NOT_STARTED -> "could not be started";
      case STOPPED -> "stopped";
      case null -> "did not run";
    };
  }

  /** Does what the user approved. */
  private void carryOut(AgentRun run, ProjectInfo project, int number) {
    UUID id = run.taskId();
    if (executions.operation(id, number).kind() == OperationKind.COMMAND) {
      try {
        commandRunner.run(project, id, number, run::waitingFor);
      } finally {
        run.waitingFor(null);
      }
      return;
    }
    try {
      writer.run(project, id, number);
    } catch (RollbackIncompleteException e) {
      log.warn("Task {}: operation {} was left half done", id, number, e);
      throw new AgentFailure(
          ROLLBACK_INCOMPLETE, "the changes stopped halfway, and " + e.getMessage(), e);
    } catch (WriteRefusedException e) {
      throw new AgentFailure(
          e.problem().name(), "the project no longer accepts the approved changes", e);
    } catch (UncheckedIOException e) {
      log.warn("Task {}: operation {} could not be written", id, number, e);
      throw new AgentFailure(
          WRITE_FAILED, "a file could not be written; the ones written before were put back", e);
    }
  }

  /**
   * Runs the project's verifications and then the review. All verifications run even if one fails:
   * whoever corrects the result sees everything at once.
   */
  private void verify(
      AgentRun run, TaskInfo task, ProjectInfo project, PlanInfo plan, Supplier<String> model) {
    UUID id = task.id();
    List<CommandInfo> verifications =
        commands.policy(project.id()).allowed().stream().filter(CommandInfo::verification).toList();
    run.check();
    NextMove move = records.nextVerification(id, verifications);
    if (move.kind() == NextMove.Kind.ASK) {
      records.ask(id, move.operation());
      return;
    }
    workflow.advance(id, TaskState.VALIDATING, "every step is done");
    List<OperationInfo> failed = new ArrayList<>();
    for (int number : records.approvedVerifications(id)) {
      run.check();
      carryOut(run, project, number);
      run.check();
      OperationInfo done = executions.operation(id, number);
      if (!done.command().succeeded()) {
        failed.add(done);
      }
    }
    if (!failed.isEmpty()) {
      correct(run, task, project, plan, failed, model);
      return;
    }
    // Asked of the files, not of this round: one verification may have changed what another saw.
    workflow.advance(
        id, TaskState.REVIEWING, evidence.about(project, current(id)).verifications().summary());
    review(run, task, project, model);
  }

  /**
   * Has the Debugger find out why verifications failed, and asks the user about its correction.
   *
   * @throws AgentFailure when there is none to ask about. The user can still fix the files and
   *     resume, or ask for more corrections with {@link TaskService#debug}
   */
  private void correct(
      AgentRun run,
      TaskInfo task,
      ProjectInfo project,
      PlanInfo plan,
      List<OperationInfo> failed,
      Supplier<String> model) {
    UUID id = task.id();
    String what =
        "a verification failed: "
            + failed.stream()
                .map(check -> check.command().name() + " (" + ending(check.command()) + ")")
                .collect(Collectors.joining(", "));
    ExecutionInfo execution = current(id);
    if (workflow.correctionsLeft(id) == 0) {
      boolean tried =
          execution.steps().stream().anyMatch(step -> step.origin() == StepOrigin.CORRECTION);
      throw tried
          ? new AgentFailure(
              TaskWorkflow.ITERATION_LIMIT, "after every correction allowed, " + what)
          : new AgentFailure(TaskWorkflow.VALIDATION_FAILED, what);
    }
    DiagnosisDraft diagnosis;
    try {
      String name = model.get();
      diagnosis =
          desk.doing(
              id,
              debugger,
              "Finding why a verification failed",
              () -> {
                Toolbox.Session tools = toolbox.open(debugger, run, project);
                TaskContext context =
                    changeContexts.forDebug(
                        task, plan, changed.of(execution, tools.reader()), failed, tools);
                return debugging.investigate(debugger, task, project, name, context, tools, run);
              });
    } catch (RuntimeException e) {
      AgentFailure failure = AgentFailure.of(e);
      records.note(id, LogLevel.WARN, "The failure was not investigated: " + failure.getMessage());
      throw new AgentFailure(TaskWorkflow.VALIDATION_FAILED, what, failure);
    }
    run.check();
    if (diagnosis.correction() == null) {
      records.note(id, LogLevel.WARN, "Probable cause: " + diagnosis.cause());
      throw new AgentFailure(
          TaskWorkflow.VALIDATION_FAILED,
          what + "; changing files of the project does not seem to solve it, see the log");
    }
    records.proposeCorrection(
        id,
        what,
        new CorrectionInfo(
            CorrectionSource.VERIFICATION,
            diagnosis.cause(),
            diagnosis.correction().title(),
            diagnosis.correction().description(),
            diagnosis.correction().files()));
  }

  /** Reviews the result, and either asks the user about a correction or ends the task. */
  private void review(AgentRun run, TaskInfo task, ProjectInfo project, Supplier<String> model) {
    UUID id = task.id();
    ReviewFlow.Outcome outcome = reviews.review(run, task, project, model);
    run.check();
    String how;
    if (outcome.missing() != null) {
      how = "no review: " + outcome.missing();
    } else if (outcome.review().verdict() == ReviewVerdict.APPROVED) {
      how = "the review found nothing serious";
    } else if (workflow.correctionsLeft(id) > 0) {
      records.proposeCorrection(
          id, "the review asks for changes", ReviewFlow.correction(outcome.review()));
      return;
    } else {
      how = "no correction is left, and findings of the review are still open";
    }
    complete(run, task, project, how, model);
  }

  /**
   * Ends the task, saying what is known of the files it leaves. The Memory Agent comes before the
   * end: after it, nothing would pick up an interrupted run. What it answers is kept with the end,
   * not before: until then the task may still be cancelled.
   */
  private void complete(
      AgentRun run, TaskInfo task, ProjectInfo project, String how, Supplier<String> model) {
    UUID id = task.id();
    List<NoteDraft> drafts = memory.ask(run, task, project, ending(id, project, how), model);
    run.check();
    // Read again: the model may have taken minutes, and the user goes on working.
    ClosingMemory.Ending ending = ending(id, project, how);
    memory.keep(
        run,
        task,
        project,
        ending,
        drafts,
        () -> workflow.advance(id, TaskState.COMPLETED, ending.text()));
    log.info("Task {} is completed", id);
  }

  private ClosingMemory.Ending ending(UUID id, ProjectInfo project, String how) {
    ExecutionInfo execution = current(id);
    ResultEvidence.Known known = evidence.about(project, execution);
    String text = how;
    if (known.reviewOutdated()) {
      text += "; the files may have changed after the review";
    }
    if (!known.verifications().shortfall().isEmpty()) {
      text += "; " + known.verifications().shortfall();
    }
    return new ClosingMemory.Ending(execution, known, text);
  }

  private ExecutionInfo current(UUID taskId) {
    return executions.list(taskId).getLast();
  }

  private List<OperationInfo> ofStep(UUID taskId, int index) {
    return changed.ofExecution(current(taskId)).stream()
        .filter(operation -> Objects.equals(operation.stepIndex(), index))
        .toList();
  }
}
