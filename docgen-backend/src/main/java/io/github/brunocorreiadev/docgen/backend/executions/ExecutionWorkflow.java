package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.tasks.CheckpointDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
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
  private final ExecutionLog log;
  private final Clock clock;

  ExecutionWorkflow(
      TaskWorkflow workflow,
      TaskService tasks,
      ExecutionRepository executions,
      ExecutionStepRepository steps,
      ExecutionOperationRepository operations,
      ExecutionFileRepository files,
      ExecutionLog log,
      Clock clock) {
    this.workflow = workflow;
    this.tasks = tasks;
    this.executions = executions;
    this.steps = steps;
    this.operations = operations;
    this.files = files;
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
   * @param resumed whether an earlier attempt may have written some of them
   */
  record Begun(List<FileChange> changes, boolean resumed) {}

  /** Records that an approved change set is being written, before the first write. */
  @Transactional
  Begun begin(UUID taskId, int number) {
    lock(taskId);
    ExecutionOperation operation = operation(taskId, number);
    boolean resumed = operation.state() == OperationStatus.RUNNING;
    operation.run();
    return new Begun(changes(operation), resumed);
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

  /** Records that nothing was written because files changed; the step will be proposed again. */
  @Transactional
  void outdated(UUID taskId, int number, List<String> changed) {
    workflow.lock(taskId);
    Execution execution = latest(taskId);
    ExecutionOperation operation = operation(taskId, number);
    String why = "Changed since the proposal: " + ChangePreparer.named(changed);
    operation.finish(
        OperationStatus.OUTDATED, TaskText.clean(why, MAX_SUMMARY_LENGTH), clock.instant());
    askAgain(execution, operation);
    log.add(execution, LogLevel.WARN, "Nothing was written. " + why);
  }

  /**
   * Records that a write failed and was undone. The operation stays open, so that a resume tries
   * again without asking again; unless the task is over, and nobody will resume it.
   */
  @Transactional
  void failed(UUID taskId, int number) {
    if (workflow.lock(taskId).isFinal()) {
      operation(taskId, number)
          .finish(OperationStatus.FAILED, "The files could not be written", clock.instant());
    }
  }

  /** Closes a step whose operations are all decided and done. */
  @Transactional
  public void finishStep(UUID taskId, int index) {
    Execution execution = lock(taskId);
    ExecutionStep step = step(execution, index);
    workflow.checkpoint(
        taskId, new CheckpointDraft("step-" + index, index, Map.of("step", index), Map.of()));
    step.finish(StepState.SUCCEEDED, clock.instant());
    int total = steps.findByExecutionIdOrderByIndexAsc(execution.id()).size();
    log.stepCompleted(execution, step);
    log.progress(execution, index, total, step.title());
    log.add(execution, LogLevel.INFO, "Step " + index + " of " + total + " finished");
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
    List<ExecutionFileRepository.Row> rows = files.summaries(List.of(operation.id()));
    List<String> what = new ArrayList<>();
    for (ChangeAction action : ChangeAction.values()) {
      long count = rows.stream().filter(row -> row.getAction() == action).count();
      if (count > 0) {
        what.add(action.name().toLowerCase(java.util.Locale.ROOT) + " " + count);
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
        .orElseThrow(() -> new IllegalStateException("The plan has no step " + index));
  }

  private ExecutionOperation operation(UUID taskId, int number) {
    return operations
        .findByTaskIdAndNumber(taskId, number)
        .orElseThrow(() -> new IllegalStateException("The task has no operation " + number));
  }
}
