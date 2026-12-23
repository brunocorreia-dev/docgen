package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.commands.CommandText;
import io.github.brunocorreiadev.docgen.backend.tasks.CheckpointDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * The records of an execution as the Orchestrator moves it on: steps, operations and what became of
 * them. Users never reach this class; they use {@link ExecutionService} and decide through {@code
 * TaskService}.
 *
 * <p>Where the work stands is always in the database, never only in memory: after an approval, a
 * restart or a resume, {@link #next} reads what to do from the operations themselves.
 *
 * <p>Every method takes the task's lock first, so a cancellation comes wholly before or after it.
 */
@Service
public class ExecutionWorkflow {

  public static final int MAX_SUMMARY_LENGTH = 4000;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final TaskWorkflow workflow;
  private final TaskService tasks;
  private final ExecutionRepository executions;
  private final ExecutionStepRepository steps;
  private final ExecutionOperationRepository operations;
  private final ExecutionFileRepository files;
  private final ExecutionCommandRepository commands;
  private final ExecutionCorrectionRepository corrections;
  private final CommandService declared;
  private final AuditService audit;
  private final ExecutionLog log;
  private final Clock clock;

  ExecutionWorkflow(
      TaskWorkflow workflow,
      TaskService tasks,
      ExecutionRepository executions,
      ExecutionStepRepository steps,
      ExecutionOperationRepository operations,
      ExecutionFileRepository files,
      ExecutionCommandRepository commands,
      ExecutionCorrectionRepository corrections,
      CommandService declared,
      AuditService audit,
      ExecutionLog log,
      Clock clock) {
    this.workflow = workflow;
    this.tasks = tasks;
    this.executions = executions;
    this.steps = steps;
    this.operations = operations;
    this.files = files;
    this.commands = commands;
    this.corrections = corrections;
    this.declared = declared;
    this.audit = audit;
    this.log = log;
    this.clock = clock;
  }

  /** Shows the step as the one in progress; safe to call again after an approval or a resume. */
  @Transactional
  public void startStep(UUID taskId, int index) {
    Execution execution = lock(taskId);
    ExecutionStep step = step(execution, index);
    workflow.startStep(taskId, step.title());
    if (step.state() != StepState.RUNNING) {
      step.start(clock.instant());
      log.stepStarted(execution, step);
      log.add(execution, LogLevel.INFO, "Step " + index + " started: " + step.title());
    }
  }

  /** What to do next in a step, from what was proposed, decided and done so far. */
  @Transactional
  public NextMove next(UUID taskId, int index) {
    Execution execution = lock(taskId);
    for (ExecutionOperation operation : ofStep(execution, index)) {
      switch (operation.state()) {
        case APPROVED, RUNNING -> {
          return new NextMove(NextMove.Kind.CARRY_OUT, operation.number());
        }
        case PROPOSED -> {
          return new NextMove(NextMove.Kind.ASK, operation.number());
        }
        case WAITING_APPROVAL ->
            throw new IllegalStateException(
                "Operation " + operation.number() + " waits for the user, but the task does not");
        default -> {
          // Over: the next one decides.
        }
      }
    }
    boolean answered = step(execution, index).answered();
    return new NextMove(answered ? NextMove.Kind.FINISH : NextMove.Kind.WORK, 0);
  }

  /**
   * Records the Executor's answer for a step. Files to delete become an operation of their own,
   * which is asked after the others are written: a deletion is always a separate question (D-36).
   */
  @Transactional
  public void propose(UUID taskId, int index, PreparedChanges changes) {
    Execution execution = lock(taskId);
    ExecutionStep step = step(execution, index);
    String summary = TaskText.clean(changes.summary(), MAX_SUMMARY_LENGTH);
    step.answer(summary);
    Map<Boolean, List<FileChange>> byDeletion =
        changes.files().stream()
            .collect(Collectors.partitioningBy(file -> file.action() == ChangeAction.DELETE));
    if (!byDeletion.get(false).isEmpty()) {
      save(
          execution,
          index,
          OperationKind.CHANGE_SET,
          summary,
          changes.warnings(),
          byDeletion.get(false));
    }
    if (!byDeletion.get(true).isEmpty()) {
      save(
          execution,
          index,
          OperationKind.DELETION,
          summary,
          changes.warnings(),
          byDeletion.get(true));
    }
    if (changes.files().isEmpty()) {
      log.add(execution, LogLevel.INFO, "Step " + index + " needs no change to the files");
    }
  }

  private void save(
      Execution execution,
      int index,
      OperationKind kind,
      String summary,
      List<String> warnings,
      List<FileChange> changes) {
    ExecutionOperation operation =
        operations.save(
            new ExecutionOperation(
                execution,
                nextNumber(execution.taskId()),
                index,
                kind,
                summary,
                JSON.writeValueAsString(warnings),
                clock.instant()));
    int position = 0;
    for (FileChange change : changes) {
      files.save(new ExecutionFile(operation.id(), position++, change));
    }
  }

  /**
   * Records that a command is wanted: by the Executor in a step, or as a verification.
   *
   * @param index the step, or null for a verification
   * @return the operation's number; it is already approved when the user pre-approved the command
   */
  @Transactional
  public int proposeCommand(UUID taskId, Integer index, CommandInfo command) {
    return saveCommand(lock(taskId), index, command);
  }

  private int saveCommand(Execution execution, Integer index, CommandInfo command) {
    ExecutionOperation operation =
        new ExecutionOperation(
            execution,
            nextNumber(execution.taskId()),
            index,
            OperationKind.COMMAND,
            "Run the command " + command.name(),
            "[]",
            clock.instant());
    if (command.preapproved()) {
      operation.preapprove(clock.instant());
    }
    operations.save(operation);
    commands.save(new ExecutionCommand(operation.id(), command));
    return operation.number();
  }

  /**
   * What to do next once every step is done: ask about the verifications one by one, while the task
   * may still wait for the user, and then {@code FINISH}. The first call of a round records them.
   *
   * <p>Between two calls the user may take hours to answer, and change the commands meanwhile. Each
   * call therefore looks again at what has not run: once the task is {@code VALIDATING}, there is
   * no way back to a question.
   *
   * @param verifications the commands the project runs to check a result, as declared now
   */
  @Transactional
  public NextMove nextVerification(UUID taskId, List<CommandInfo> verifications) {
    Execution execution = lock(taskId);
    if (execution.verificationFrom() == null) {
      execution.verifyFrom(nextNumber(taskId));
      verifications.forEach(command -> saveCommand(execution, null, command));
    } else {
      renewVerifications(execution, verifications);
    }
    return round(execution).stream()
        .filter(operation -> operation.state() == OperationStatus.PROPOSED)
        .findFirst()
        .map(operation -> new NextMove(NextMove.Kind.ASK, operation.number()))
        .orElse(new NextMove(NextMove.Kind.FINISH, 0));
  }

  /** Proposes again, as declared now, the verifications whose approval or proposal is void. */
  private void renewVerifications(Execution execution, List<CommandInfo> verifications) {
    for (ExecutionOperation operation : round(execution)) {
      if (operation.state() != OperationStatus.PROPOSED
          && operation.state() != OperationStatus.APPROVED) {
        continue; // Rejected: the user already said no to it in this round.
      }
      ExecutionCommand command = commands.findById(operation.id()).orElseThrow();
      Optional<CommandInfo> now =
          verifications.stream().filter(other -> other.name().equals(command.name())).findFirst();
      Optional<String> why =
          now.isEmpty()
              ? Optional.of("The command is no longer one of the project's verifications")
              : command.voidedBy(now.get());
      if (why.isPresent()) {
        outdateCommand(execution, operation, why.get());
        now.ifPresent(declaration -> saveCommand(execution, null, declaration));
      }
    }
  }

  private void outdateCommand(Execution execution, ExecutionOperation operation, String why) {
    operation.finish(OperationStatus.OUTDATED, why, clock.instant());
    log.add(execution, LogLevel.WARN, "Operation " + operation.number() + " did not run. " + why);
  }

  /** The numbers of the verifications of this round the user approved and that have not run. */
  @Transactional
  public List<Integer> approvedVerifications(UUID taskId) {
    workflow.requireLocked(taskId, TaskState.VALIDATING);
    return round(latest(taskId)).stream()
        .filter(operation -> operation.state() == OperationStatus.APPROVED)
        .map(ExecutionOperation::number)
        .toList();
  }

  /** The verifications of this round. */
  private List<ExecutionOperation> round(Execution execution) {
    return afterTheSteps(execution, OperationKind.COMMAND);
  }

  private List<ExecutionOperation> afterTheSteps(Execution execution, OperationKind kind) {
    return operations.findByExecutionIdOrderByNumberAsc(execution.id()).stream()
        .filter(operation ->
            operation.stepIndex() == null
                && operation.kind() == kind
                && execution.verificationFrom() != null
                && operation.number() >= execution.verificationFrom())
        .toList();
  }

  /**
   * Takes the task back to {@code EXECUTING} and asks the user whether to correct what was found
   * (D-49). Counts as a correction round even if they say no: the question itself is limited.
   *
   * @param reason why, for the task's history
   * @throws TaskException {@code INVALID_INPUT} when the correction is not one DocGen can take
   */
  @Transactional
  public void proposeCorrection(UUID taskId, String reason, CorrectionInfo correction) {
    TaskWorkflow.requireValid(
        new PlanDraft(
            correction.cause(),
            List.of(
                new PlanDraft.Step(
                    correction.title(), correction.description(), correction.files())),
            List.of(),
            List.of()));
    workflow.advance(taskId, TaskState.EXECUTING, reason);
    Execution execution = lock(taskId);
    ExecutionOperation operation =
        operations.save(
            new ExecutionOperation(
                execution,
                nextNumber(taskId),
                null,
                OperationKind.CORRECTION,
                correction.title(),
                "[]",
                clock.instant()));
    corrections.save(new ExecutionCorrection(operation.id(), correction));
    ask(taskId, operation.number());
  }

  /** What the user answered to a correction that nobody acted on yet. */
  public enum CorrectionAnswer {
    /** There is no such answer. */
    NONE,
    /** Accepted: the execution has one more step now. */
    ACCEPTED,
    /** A verification still fails and stays that way. */
    REFUSED_AFTER_VERIFICATION,
    /** The result stays as it is, with what the review found in it. */
    REFUSED_AFTER_REVIEW
  }

  /** Acts on the user's answer to the correction of this round, if there was one. */
  @Transactional
  public CorrectionAnswer settleCorrection(UUID taskId) {
    Execution execution = lock(taskId);
    ExecutionOperation operation =
        afterTheSteps(execution, OperationKind.CORRECTION).stream()
            .reduce((first, last) -> last)
            .orElse(null);
    if (operation == null) {
      return CorrectionAnswer.NONE;
    }
    CorrectionInfo correction = corrections.findById(operation.id()).orElseThrow().toInfo();
    return switch (operation.state()) {
      case APPROVED -> {
        operation.finish(OperationStatus.DONE, null, clock.instant());
        addStep(
            execution,
            StepOrigin.CORRECTION,
            correction.title(),
            correction.description(),
            correction.files());
        execution.forgetVerifications();
        yield CorrectionAnswer.ACCEPTED;
      }
      case REJECTED ->
          correction.source() == CorrectionSource.REVIEW
              ? CorrectionAnswer.REFUSED_AFTER_REVIEW
              : CorrectionAnswer.REFUSED_AFTER_VERIFICATION;
      default -> CorrectionAnswer.NONE;
    };
  }

  /** Adds the step that keeps the documentation true; the execution has at most one. */
  @Transactional
  public void addDocumentationStep(
      UUID taskId, String title, String description, List<String> files) {
    addStep(lock(taskId), StepOrigin.DOCUMENTATION, title, description, files);
  }

  private void addStep(
      Execution execution,
      StepOrigin origin,
      String title,
      String description,
      List<String> files) {
    int index = steps.findByExecutionIdOrderByIndexAsc(execution.id()).size() + 1;
    workflow.addStep(execution.taskId(), "step-" + index + "-added");
    steps.save(ExecutionStep.added(execution.id(), index, origin, title, description, files));
    log.add(execution, LogLevel.INFO, "Step " + index + " added: " + title);
  }

  /** Whether a round of verifications has begun and its files have not changed since. */
  @Transactional(readOnly = true)
  public boolean verifying(UUID taskId) {
    return latest(taskId).verificationFrom() != null;
  }

  /** A line in the log of the task's last execution. */
  @Transactional
  public void note(UUID taskId, LogLevel level, String message) {
    workflow.lock(taskId);
    log.add(latest(taskId), level, message);
  }

  /**
   * Records that an approved command is about to run. What the user approved is a copy of the
   * declaration: when that changed since, commands were turned off, or the approval was only the
   * pre-approval and the user withdrew it, the approval is void. A time limit that was reduced
   * since holds too; one that was raised does not, because nobody approved it for this run.
   *
   * <p>A command found already running was interrupted. Unlike a change set it is not repeated,
   * since nothing says how far it went: its operation fails, and whoever wants it proposes it
   * again.
   */
  @Transactional
  Optional<StartedCommand> beginCommand(UUID taskId, int number) {
    TaskState state = workflow.lock(taskId);
    if (state != TaskState.VALIDATING) {
      workflow.requireLocked(taskId, TaskState.EXECUTING);
    }
    Execution execution = latest(taskId);
    ExecutionOperation operation = operation(taskId, number);
    ExecutionCommand command = commands.findById(operation.id()).orElseThrow();
    if (operation.state() == OperationStatus.RUNNING) {
      operation.finish(OperationStatus.FAILED, "Interrupted before it finished", clock.instant());
      return Optional.empty();
    }
    UUID projectId = tasks.get(taskId).projectId();
    Optional<CommandInfo> now = declared.policy(projectId).allowed(command.name());
    Optional<String> why =
        now.isEmpty()
            ? Optional.of("The command was removed or turned off since the proposal")
            : command.voidedBy(now.get());
    if (why.isPresent()) {
      outdateCommand(execution, operation, why.get());
      return Optional.empty();
    }
    command.limitTo(now.orElseThrow().timeout());
    operation.run();
    audit.record(
        Actor.AGENT,
        "COMMAND_STARTED",
        projectId,
        taskId,
        Map.of("operation", number, "name", command.name()));
    log.add(execution, LogLevel.INFO, "Started. " + describe(operation));
    return Optional.of(new StartedCommand(command.toRun(), operation.stepIndex() == null));
  }

  /**
   * @param verification whether it checks the result of the whole execution, instead of being part
   *     of a step
   */
  record StartedCommand(CommandRun command, boolean verification) {}

  /**
   * Records how a command ended; also when the task was cancelled, which is what stopped it.
   *
   * @param contentSha256 for a verification, the content of the project it ran on; null when it is
   *     not known
   */
  @Transactional
  void commandFinished(UUID taskId, int number, CommandResult result, String contentSha256) {
    workflow.lock(taskId);
    ExecutionOperation operation = operation(taskId, number);
    ExecutionCommand command = commands.findById(operation.id()).orElseThrow();
    command.finish(result, contentSha256);
    String how =
        switch (result.outcome()) {
          case EXITED -> "exited with code " + result.exitCode();
          case TIMED_OUT -> "took too long and was stopped";
          case STOPPED -> "was stopped";
          case NOT_STARTED -> "could not be started";
        };
    boolean exited = result.outcome() == CommandResult.Outcome.EXITED;
    operation.finish(
        exited ? OperationStatus.DONE : OperationStatus.FAILED,
        exited ? null : "The command " + how,
        clock.instant());
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("operation", number);
    detail.put("name", command.name());
    detail.put("outcome", result.outcome().name());
    detail.put("exitCode", result.exitCode());
    audit.record(Actor.AGENT, "COMMAND_FINISHED", tasks.get(taskId).projectId(), taskId, detail);
    log.add(
        latest(taskId),
        result.succeeded() ? LogLevel.INFO : LogLevel.WARN,
        "The command "
            + command.name()
            + " "
            + how
            + " after "
            + result.duration().toSeconds()
            + " s");
  }

  /** Stops the task until the user decides on the operation. */
  @Transactional
  public void ask(UUID taskId, int number) {
    Execution execution = lock(taskId);
    ExecutionOperation operation = operation(taskId, number);
    String question = describe(operation);
    operation.ask();
    workflow.requestOperationApproval(taskId, number, question);
    log.add(execution, LogLevel.INFO, "Waiting for approval. " + question);
  }

  /**
   * The files of an approved operation, about to be written.
   *
   * @param permissions those of the files to delete, by path; one that is not known is left out
   * @param resumed whether an earlier attempt may have written some of them
   */
  record Begun(
      List<FileChange> changes,
      Map<String, Set<PosixFilePermission>> permissions,
      boolean resumed) {}

  /**
   * Records that an approved change set is being written, before the first write.
   *
   * @param permissions the permissions of a file by its path, empty when it is not there any more:
   *     what an earlier attempt recorded before deleting it then stays
   */
  @Transactional
  Begun begin(
      UUID taskId, int number, Function<String, Optional<Set<PosixFilePermission>>> permissions) {
    lock(taskId);
    ExecutionOperation operation = operation(taskId, number);
    boolean resumed = operation.state() == OperationStatus.RUNNING;
    operation.run();
    List<FileChange> changes = new ArrayList<>();
    Map<String, Set<PosixFilePermission>> known = new HashMap<>();
    for (ExecutionFile file : files.findByOperationIdOrderByPositionAsc(operation.id())) {
      FileChange change = file.toChange();
      changes.add(change);
      if (change.action() == ChangeAction.DELETE) {
        permissions.apply(change.path()).ifPresent(file::remember);
        if (file.beforePermissions() != null) {
          known.put(change.path(), file.beforePermissions());
        }
      }
    }
    return new Begun(changes, known, resumed);
  }

  /**
   * Records that a change set is on disk, with a checkpoint of its files. Also when the task was
   * cancelled in the meantime: the files are written either way, and the history says so.
   */
  @Transactional
  void applied(UUID taskId, int number) {
    TaskState state = workflow.lock(taskId);
    Execution execution = latest(taskId);
    ExecutionOperation operation = operation(taskId, number);
    operation.finish(OperationStatus.DONE, null, clock.instant());
    List<FileChange> changes = changes(operation);
    log.add(execution, LogLevel.INFO, "Done. " + describe(operation));
    if (!state.isWorking()) {
      return;
    }
    Map<String, String> touched = new LinkedHashMap<>();
    changes.forEach(change -> touched.put(change.path(), change.afterSha256()));
    workflow.checkpoint(
        taskId,
        new CheckpointDraft(
            "operation-" + number,
            tasks.get(taskId).progress().completedSteps(),
            Map.of("operation", number),
            touched));
  }

  /**
   * Records that nothing of the change set is on disk because files changed; the step will be
   * proposed again.
   *
   * @param resumed whether an interrupted attempt came before: it may have written files, which
   *     were put back now, and the changed ones may still have some of it
   */
  @Transactional
  void outdated(UUID taskId, int number, List<String> changed, boolean resumed) {
    workflow.lock(taskId);
    Execution execution = latest(taskId);
    ExecutionOperation operation = operation(taskId, number);
    String why = "Changed since the proposal: " + ChangePreparer.named(changed);
    operation.finish(
        OperationStatus.OUTDATED, TaskText.clean(why, MAX_SUMMARY_LENGTH), clock.instant());
    askAgain(execution, operation);
    log.add(
        execution,
        LogLevel.WARN,
        resumed
            ? "What the interrupted attempt had written was put back, except in the files somebody"
                + " changed after it, which stay as they are. "
                + why
            : "Nothing was written. " + why);
  }

  /**
   * Records that a write failed. The operation stays open, so that a resume tries again without
   * asking again; unless the task is over, and nobody will resume it.
   *
   * @param left the files that could not be put back; empty when the write was undone. They are
   *     kept with the operation, because a cancelled task has no failure to tell them in.
   */
  @Transactional
  void failed(UUID taskId, int number, List<String> left) {
    boolean over = workflow.lock(taskId).isFinal();
    ExecutionOperation operation = operation(taskId, number);
    String why = "The files could not be written";
    if (!left.isEmpty()) {
      why =
          TaskText.clean(
              "Not everything could be undone. Still changed: " + String.join(", ", left),
              MAX_SUMMARY_LENGTH);
      operation.explain(why);
      log.add(latest(taskId), LogLevel.ERROR, "Operation " + number + " stopped. " + why);
    }
    if (over) {
      operation.finish(OperationStatus.FAILED, why, clock.instant());
    }
  }

  /**
   * Gives up a step that only helps, so that the ones that were asked for do not depend on it
   * (D-49).
   */
  @Transactional
  public void skipStep(UUID taskId, int index, String why) {
    Execution execution = lock(taskId);
    log.add(execution, LogLevel.WARN, "Step " + index + " was skipped: " + why);
    close(execution, index, StepState.SKIPPED);
  }

  /** Closes a step whose operations are all decided and done. */
  @Transactional
  public void finishStep(UUID taskId, int index) {
    Execution execution = lock(taskId);
    close(execution, index, StepState.SUCCEEDED);
    int total = steps.findByExecutionIdOrderByIndexAsc(execution.id()).size();
    log.add(execution, LogLevel.INFO, "Step " + index + " of " + total + " finished");
  }

  private void close(Execution execution, int index, StepState end) {
    UUID taskId = execution.taskId();
    ExecutionStep step = step(execution, index);
    workflow.checkpoint(
        taskId, new CheckpointDraft("step-" + index, index, Map.of("step", index), Map.of()));
    step.finish(end, clock.instant());
    int total = steps.findByExecutionIdOrderByIndexAsc(execution.id()).size();
    log.stepCompleted(execution, step);
    log.progress(execution, index, total, step.title());
  }

  /** The answer of the step an operation came from no longer stands, nor what else was in it. */
  void askAgain(Execution execution, ExecutionOperation operation) {
    if (operation.stepIndex() == null) {
      return;
    }
    step(execution, operation.stepIndex()).askAgain();
    for (ExecutionOperation other : ofStep(execution, operation.stepIndex())) {
      if (other.state() == OperationStatus.PROPOSED) {
        other.finish(OperationStatus.WITHDRAWN, null, clock.instant());
      }
    }
  }

  /** One sentence about an operation, from its files and not from the model's words. */
  private String describe(ExecutionOperation operation) {
    if (operation.kind() == OperationKind.COMMAND) {
      ExecutionCommand command = commands.findById(operation.id()).orElseThrow();
      return TaskText.truncate(
          "Operation "
              + operation.number()
              + ": run "
              + command.name()
              + ": "
              + CommandText.of(command.line()),
          TaskService.MAX_COMMENT_LENGTH);
    }
    if (operation.kind() == OperationKind.CORRECTION) {
      CorrectionInfo correction = corrections.findById(operation.id()).orElseThrow().toInfo();
      return "Operation "
          + operation.number()
          + (correction.source() == CorrectionSource.REVIEW
              ? ": correct what the review found: "
              : ": correct what made a verification fail: ")
          + correction.title();
    }
    List<ExecutionFileRepository.Row> rows = files.summaries(List.of(operation.id()));
    List<String> what = new ArrayList<>();
    for (ChangeAction action : ChangeAction.values()) {
      long count = rows.stream().filter(row -> row.getAction() == action).count();
      if (count > 0) {
        what.add(action.name().toLowerCase(Locale.ROOT) + " " + count);
      }
    }
    return "Operation "
        + operation.number()
        + ": "
        + String.join(", ", what)
        + (rows.size() == 1 ? " file: " : " files: ")
        + ChangePreparer.named(rows.stream().map(ExecutionFileRepository.Row::getPath).toList());
  }

  private List<FileChange> changes(ExecutionOperation operation) {
    return files.findByOperationIdOrderByPositionAsc(operation.id()).stream()
        .map(ExecutionFile::toChange)
        .toList();
  }

  private int nextNumber(UUID taskId) {
    return operations
            .findTopByTaskIdOrderByNumberDesc(taskId)
            .map(ExecutionOperation::number)
            .orElse(0)
        + 1;
  }

  /** The running execution of a task that is still {@code EXECUTING}, locked. */
  private Execution lock(UUID taskId) {
    workflow.requireLocked(taskId, TaskState.EXECUTING);
    return latest(taskId);
  }

  private Execution latest(UUID taskId) {
    return executions
        .findTopByTaskIdOrderByNumberDesc(taskId)
        .orElseThrow(() -> new IllegalStateException("Task " + taskId + " has no execution"));
  }

  private List<ExecutionOperation> ofStep(Execution execution, int index) {
    return operations.findByExecutionIdOrderByNumberAsc(execution.id()).stream()
        .filter(operation -> Objects.equals(operation.stepIndex(), index))
        .toList();
  }

  private ExecutionStep step(Execution execution, int index) {
    return steps
        .findByExecutionIdAndIndex(execution.id(), index)
        .orElseThrow(() -> new IllegalStateException("The execution has no step " + index));
  }

  private ExecutionOperation operation(UUID taskId, int number) {
    return operations
        .findByTaskIdAndNumber(taskId, number)
        .orElseThrow(() -> new IllegalStateException("The task has no operation " + number));
  }
}
