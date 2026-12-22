package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.agents.AgentTool.ToolFailure;
import io.github.brunocorreiadev.docgen.backend.agents.AgentTool.ToolResult;
import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeSetRunner;
import io.github.brunocorreiadev.docgen.backend.executions.CommandRun;
import io.github.brunocorreiadev.docgen.backend.executions.CommandRunner;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow;
import io.github.brunocorreiadev.docgen.backend.executions.FileChange;
import io.github.brunocorreiadev.docgen.backend.executions.NextMove;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.backend.executions.PreparedChanges;
import io.github.brunocorreiadev.docgen.backend.executions.RollbackIncompleteException;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The Orchestrator's part of an execution: from an approved plan to its end, one step at a time
 * (D-48).
 *
 * <p>It keeps nothing in memory between two runs. Each time it asks the records what comes next, so
 * the first run, the one after an approval and the one after a restart are the same code. Whenever
 * the user has to decide, the run ends and the thread is free.
 */
@Component
class ExecutionFlow {

  static final String VALIDATION_FAILED = "VALIDATION_FAILED";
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
  private final Toolbox toolbox;
  private final AgentDesk desk;
  private final AgentDefinition executor;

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
      Toolbox toolbox,
      AgentDesk desk,
      AgentDefinition executorDefinition) {
    this.tasks = tasks;
    this.workflow = workflow;
    this.executions = executions;
    this.records = records;
    this.writer = writer;
    this.commandRunner = commandRunner;
    this.commands = commands;
    this.contexts = contexts;
    this.executing = executing;
    this.toolbox = toolbox;
    this.desk = desk;
    this.executor = executorDefinition;
  }

  /**
   * Goes on with a task in {@code EXECUTING} until it is over or waits for the user.
   *
   * @param model the task's model, asked for only when the Executor has to work
   */
  void run(AgentRun run, TaskInfo task, ProjectInfo project, Supplier<String> model) {
    PlanInfo plan = tasks.plan(task.id());
    for (PlanInfo.Step step : plan.steps()) {
      if (step.index() > task.progress().completedSteps()
          && !finished(run, new StepWork(task, project, plan, step, null), model)) {
        return;
      }
    }
    verify(run, project, task.id());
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
          try {
            PreparedChanges changes = propose(run, work, model.get());
            run.check();
            records.propose(id, index, changes);
          } catch (AgentPause e) {
            // The operation that needs the user is recorded: the next move asks about it.
          }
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
    StepWork answered =
        new StepWork(work.task(), work.project(), work.plan(), work.step(), feedback(before));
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
          TaskContext context = contexts.forStep(answered, before, this::changesOf, tools);
          return executing.propose(executor, answered, model, context, tools, run);
        });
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
   * Runs the project's verifications and ends the task. All of them run even if one fails: the user
   * fixes everything at once. The reviewer comes in B7.3; until then the task passes through {@code
   * REVIEWING} and its history says that nobody but the user reviewed it.
   */
  private void verify(AgentRun run, ProjectInfo project, UUID id) {
    List<CommandInfo> verifications =
        commands.policy(project.id()).allowed().stream().filter(CommandInfo::verification).toList();
    run.check();
    NextMove move = records.nextVerification(id, verifications);
    if (move.kind() == NextMove.Kind.ASK) {
      records.ask(id, move.operation());
      return;
    }
    workflow.advance(id, TaskState.VALIDATING, "every step of the plan is done");
    List<String> passed = new ArrayList<>();
    List<String> failed = new ArrayList<>();
    for (int number : records.approvedVerifications(id)) {
      run.check();
      carryOut(run, project, number);
      run.check();
      CommandRun done = executions.operation(id, number).command();
      if (done.succeeded()) {
        passed.add(done.name());
      } else {
        failed.add(done.name() + " (" + ending(done) + ")");
      }
    }
    if (!failed.isEmpty()) {
      throw new AgentFailure(
          VALIDATION_FAILED, "a verification failed: " + String.join(", ", failed));
    }
    workflow.advance(
        id,
        TaskState.REVIEWING,
        passed.isEmpty() ? "no verification ran" : "verified by " + String.join(", ", passed));
    workflow.advance(
        id,
        TaskState.COMPLETED,
        "no automatic review: the user approved each change"
            + (passed.isEmpty() ? ", and nothing was verified" : ""));
    log.info("Task {} is completed", id);
  }

  private List<OperationInfo> ofStep(UUID taskId, int index) {
    ExecutionInfo current = executions.list(taskId).getLast();
    return executions.operations(taskId).stream()
        .filter(operation ->
            operation.executionId().equals(current.id())
                && Objects.equals(operation.stepIndex(), index))
        .toList();
  }
}
