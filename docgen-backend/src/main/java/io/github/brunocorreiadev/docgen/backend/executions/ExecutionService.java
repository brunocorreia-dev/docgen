package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.executions.ExecutionException.Reason;
import io.github.brunocorreiadev.docgen.backend.tasks.CheckpointDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a user can do with executions: start one and read them all. Deciding on an operation is
 * {@code TaskService.approve} and {@code reject}, like deciding on a plan.
 */
@Service
public class ExecutionService {

  /** Most lines {@link #log} returns. */
  public static final int MAX_LOG_LIMIT = 500;

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

  private final TaskService tasks;
  private final TaskWorkflow workflow;
  private final ProjectService projects;
  private final ExecutionRepository executions;
  private final ExecutionStepRepository steps;
  private final ExecutionOperationRepository operations;
  private final ExecutionFileRepository files;
  private final ExecutionCommandRepository commands;
  private final ExecutionCorrectionRepository corrections;
  private final ExecutionLogRepository lines;
  private final ExecutionLog log;
  private final Clock clock;

  ExecutionService(
      TaskService tasks,
      TaskWorkflow workflow,
      ProjectService projects,
      ExecutionRepository executions,
      ExecutionStepRepository steps,
      ExecutionOperationRepository operations,
      ExecutionFileRepository files,
      ExecutionCommandRepository commands,
      ExecutionCorrectionRepository corrections,
      ExecutionLogRepository lines,
      ExecutionLog log,
      Clock clock) {
    this.tasks = tasks;
    this.workflow = workflow;
    this.projects = projects;
    this.executions = executions;
    this.steps = steps;
    this.operations = operations;
    this.files = files;
    this.commands = commands;
    this.corrections = corrections;
    this.lines = lines;
    this.log = log;
    this.clock = clock;
  }

  /**
   * Starts executing the approved plan of a task. The Orchestrator takes it from there once this
   * commits. Refused before anything starts when the project does not allow writes: the user would
   * otherwise find out after reviewing the first diff.
   */
  @Transactional
  public ExecutionInfo start(UUID taskId) {
    TaskInfo task = tasks.startExecution(taskId);
    ProjectInfo project = projects.open(task.projectId()).project();
    if (!project.repositoryWriteAllowed()) {
      throw new ExecutionException(Reason.WRITE_NOT_ALLOWED, project.name());
    }
    PlanInfo plan = tasks.plan(taskId);
    int number =
        executions.findTopByTaskIdOrderByNumberDesc(taskId).map(Execution::number).orElse(0) + 1;
    Execution execution =
        executions.save(new Execution(taskId, number, plan.version(), clock.instant()));
    for (PlanInfo.Step step : plan.steps()) {
      steps.save(new ExecutionStep(execution.id(), step.index(), step.title()));
    }
    // From here on a resume goes on executing instead of planning again.
    workflow.checkpoint(
        taskId,
        new CheckpointDraft("execution-" + number, 0, Map.of("execution", number), Map.of()));
    log.add(
        execution,
        LogLevel.INFO,
        "Execution " + number + " of plan version " + plan.version() + " started");
    return info(execution);
  }

  /** The executions of a task, oldest first. */
  @Transactional(readOnly = true)
  public List<ExecutionInfo> list(UUID taskId) {
    tasks.get(taskId);
    return executions.findByTaskIdOrderByNumberAsc(taskId).stream().map(this::info).toList();
  }

  @Transactional(readOnly = true)
  public ExecutionInfo get(UUID executionId) {
    return info(load(executionId));
  }

  /** Every operation of a task, oldest first. */
  @Transactional(readOnly = true)
  public List<OperationInfo> operations(UUID taskId) {
    tasks.get(taskId);
    return infos(operations.findByTaskIdOrderByNumberAsc(taskId));
  }

  @Transactional(readOnly = true)
  public OperationInfo operation(UUID taskId, int number) {
    return infos(List.of(loadOperation(taskId, number))).getFirst();
  }

  /** The files of an operation with their whole texts, in the order they are shown and written. */
  @Transactional(readOnly = true)
  public List<FileChange> changes(UUID taskId, int number) {
    return files.findByOperationIdOrderByPositionAsc(loadOperation(taskId, number).id()).stream()
        .map(ExecutionFile::toChange)
        .toList();
  }

  /**
   * The log of an execution after a position, oldest first.
   *
   * @param after the last sequence number already seen, or 0
   */
  @Transactional(readOnly = true)
  public List<LogEntry> log(UUID executionId, int after, int limit) {
    if (after < 0 || limit < 1 || limit > MAX_LOG_LIMIT) {
      throw new IllegalArgumentException("after must be 0 or more, limit 1 to " + MAX_LOG_LIMIT);
    }
    load(executionId);
    return lines
        .findByExecutionIdAndSequenceGreaterThanOrderBySequenceAsc(
            executionId, after, Limit.of(limit))
        .stream()
        .map(ExecutionLogLine::toEntry)
        .toList();
  }

  private Execution load(UUID executionId) {
    return executions
        .findById(executionId)
        .orElseThrow(
            () -> new ExecutionException(Reason.EXECUTION_NOT_FOUND, String.valueOf(executionId)));
  }

  private ExecutionOperation loadOperation(UUID taskId, int number) {
    tasks.get(taskId);
    return operations
        .findByTaskIdAndNumber(taskId, number)
        .orElseThrow(() ->
            new ExecutionException(
                Reason.OPERATION_NOT_FOUND, "task " + taskId + " has no operation " + number));
  }

  private ExecutionInfo info(Execution execution) {
    return new ExecutionInfo(
        execution.id(),
        execution.taskId(),
        execution.number(),
        execution.planVersion(),
        execution.state(),
        steps.findByExecutionIdOrderByIndexAsc(execution.id()).stream()
            .map(ExecutionStep::toInfo)
            .toList(),
        execution.startedAt(),
        execution.finishedAt());
  }

  private List<OperationInfo> infos(Collection<ExecutionOperation> found) {
    if (found.isEmpty()) {
      return List.of();
    }
    Map<UUID, List<OperationInfo.FileSummary>> byOperation =
        files.summaries(found.stream().map(ExecutionOperation::id).toList()).stream()
            .collect(
                Collectors.groupingBy(
                    ExecutionFileRepository.Row::getOperationId,
                    Collectors.mapping(
                        row ->
                            new OperationInfo.FileSummary(
                                row.getAction(), row.getPath(), row.getAdded(), row.getRemoved()),
                        Collectors.toList())));
    Map<UUID, CommandRun> runs =
        commands.findAllById(ids(found, OperationKind.COMMAND)).stream()
            .collect(Collectors.toMap(ExecutionCommand::operationId, ExecutionCommand::toRun));
    Map<UUID, CorrectionInfo> asked =
        corrections.findAllById(ids(found, OperationKind.CORRECTION)).stream()
            .collect(
                Collectors.toMap(ExecutionCorrection::operationId, ExecutionCorrection::toInfo));
    return found.stream()
        .map(operation ->
            new OperationInfo(
                operation.id(),
                operation.executionId(),
                operation.taskId(),
                operation.number(),
                operation.stepIndex(),
                operation.kind(),
                operation.state(),
                operation.summary(),
                JSON.readValue(operation.warnings(), STRINGS),
                byOperation.getOrDefault(operation.id(), List.of()),
                runs.get(operation.id()),
                asked.get(operation.id()),
                operation.comment(),
                operation.createdAt(),
                operation.decidedAt(),
                operation.finishedAt()))
        .toList();
  }

  private static List<UUID> ids(Collection<ExecutionOperation> found, OperationKind kind) {
    return found.stream()
        .filter(operation -> operation.kind() == kind)
        .map(ExecutionOperation::id)
        .toList();
  }
}
