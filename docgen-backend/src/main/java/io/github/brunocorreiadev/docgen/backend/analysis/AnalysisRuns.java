package io.github.brunocorreiadev.docgen.backend.analysis;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventType;
import io.github.brunocorreiadev.docgen.backend.operations.OperationChanged;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Analyses as a client that does not wait sees them: asked for, looked at by id, cancelled (D-49).
 * The API and the CLI work through here; {@link AnalysisService} does the analysis.
 *
 * <p>An analysis is an operation of the v0.1 queue, so it needs no table of its own: the operation
 * says where it is, and the report is the one the operation stored. Only the progress lives in
 * memory, because after a restart there is none.
 */
@Service
public class AnalysisRuns {

  private final AnalysisService analyses;
  private final ProjectService projects;
  private final ProjectContext context;
  private final OperationService operations;
  private final AiOperations ai;
  private final EventLog events;
  private final Map<UUID, AnalysisInfo.Progress> progress = new ConcurrentHashMap<>();
  private final Object starting = new Object();

  AnalysisRuns(
      AnalysisService analyses,
      ProjectService projects,
      ProjectContext context,
      OperationService operations,
      AiOperations ai,
      EventLog events) {
    this.analyses = analyses;
    this.projects = projects;
    this.context = context;
    this.operations = operations;
    this.ai = ai;
    this.events = events;
  }

  /**
   * Reads the project's files now and queues their analysis; the engine is started for it if it
   * does not run.
   *
   * <p>One at a time in a project: the lane runs one operation anyway, and a second analysis of the
   * same files would only make everything behind it wait.
   *
   * @param model model to use, or null for the one in the settings
   */
  public AnalysisInfo start(UUID projectId, String model) {
    String chosen = model(model);
    RepositoryStatus repository = projects.open(projectId).repositoryStatus();
    if (repository != RepositoryStatus.AVAILABLE) {
      throw new AnalysisException(
          AnalysisException.Reason.REPOSITORY_UNAVAILABLE, "repository is " + repository);
    }
    refuseSecond(projectId); // Before the files are read, and again once nothing can come between.
    ProjectContext.Prepared prepared = context.prepare(projectId, chosen);
    AiTicket<AnalysisReportInfo> ticket;
    synchronized (starting) {
      refuseSecond(projectId);
      ticket = analyses.submit(projectId, prepared, true, this::remember);
    }
    ticket.result().whenComplete((report, failure) -> progress.remove(ticket.operationId()));
    return get(projectId, ticket.operationId());
  }

  /** The project's newest analyses, newest first, without their reports. */
  public List<AnalysisInfo> list(UUID projectId) {
    projects.open(projectId); // An unknown project is an error, not a project without analyses.
    return operations.newest(projectId, AnalysisService.OPERATION_TYPE).stream()
        .map(operation -> info(operation, null))
        .toList();
  }

  public AnalysisInfo get(UUID projectId, UUID analysisId) {
    OperationInfo operation = find(projectId, analysisId);
    return info(
        operation,
        operation.state() == OperationState.SUCCEEDED
            ? analyses.ofOperation(analysisId).orElse(null)
            : null);
  }

  /** Asks for the analysis to stop; it is {@code CANCELLED} once the engine has let go of it. */
  public AnalysisInfo cancel(UUID projectId, UUID analysisId) {
    if (find(projectId, analysisId).state().isFinal() || !ai.cancel(analysisId)) {
      throw new AnalysisException(
          AnalysisException.Reason.ANALYSIS_OVER, "the analysis is already over");
    }
    return get(projectId, analysisId);
  }

  /** Runs inside the transaction of the change, which {@link EventLog} requires. */
  @EventListener
  void tell(OperationChanged change) {
    OperationInfo operation = change.operation();
    if (!operation.type().equals(AnalysisService.OPERATION_TYPE) || operation.projectId() == null) {
      return;
    }
    Map<String, Object> payload = new HashMap<>();
    payload.put("projectId", operation.projectId().toString());
    payload.put("analysisId", operation.id().toString());
    payload.put("state", operation.state().name());
    payload.put("failureCode", operation.errorCode());
    events.append(EventType.ANALYSIS_STATE_CHANGED, null, payload);
  }

  /**
   * The model an analysis would use.
   *
   * @param model the one asked for, or null for the one in the settings
   * @throws AnalysisException when there is none, or its name is malformed
   */
  public String model(String model) {
    try {
      return context.model(model);
    } catch (IllegalStateException e) {
      throw new AnalysisException(AnalysisException.Reason.MODEL_NOT_CHOSEN, "no model was chosen");
    } catch (IllegalArgumentException e) {
      throw new AnalysisException(
          AnalysisException.Reason.INVALID_MODEL, "the model name is not valid");
    }
  }

  private void refuseSecond(UUID projectId) {
    boolean running =
        operations.newest(projectId, AnalysisService.OPERATION_TYPE).stream()
            .anyMatch(operation -> !operation.state().isFinal());
    if (running) {
      throw new AnalysisException(
          AnalysisException.Reason.ANALYSIS_RUNNING, "the project is being analyzed");
    }
  }

  private OperationInfo find(UUID projectId, UUID analysisId) {
    return operations
        .find(projectId, AnalysisService.OPERATION_TYPE, analysisId)
        .orElseThrow(() ->
            new AnalysisException(
                AnalysisException.Reason.ANALYSIS_NOT_FOUND, "no analysis " + analysisId));
  }

  private void remember(StreamEvent event) {
    if (event instanceof ProgressEvent now) {
      progress.put(now.operationId(), new AnalysisInfo.Progress(now.stage(), now.percent()));
    }
  }

  private AnalysisInfo info(OperationInfo operation, AnalysisReportInfo report) {
    return new AnalysisInfo(
        operation.id(),
        operation.projectId(),
        operation.state(),
        operation.model(),
        operation.createdAt(),
        operation.startedAt(),
        operation.finishedAt(),
        operation.state() == OperationState.RUNNING ? progress.get(operation.id()) : null,
        operation.state() == OperationState.FAILED ? operation.errorCode() : null,
        operation.state() == OperationState.FAILED ? operation.errorMessage() : null,
        report);
  }
}
