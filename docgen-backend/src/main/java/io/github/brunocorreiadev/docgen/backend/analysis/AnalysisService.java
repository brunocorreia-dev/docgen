package io.github.brunocorreiadev.docgen.backend.analysis;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Code analysis of a project (EP06): the file guardian builds the context, the engine combines its
 * deterministic facts with the model's narrative, and the report is stored with the list of files
 * sent and left out.
 */
@Service
public class AnalysisService {

  public static final String OPERATION_TYPE = "CODE_ANALYSIS";

  private final AiOperations ai;
  private final ProjectContext context;
  private final AnalysisReportRepository reports;
  private final TransactionTemplate transactions;
  private final MetricsService metrics;
  private final Clock clock;

  AnalysisService(
      AiOperations ai,
      ProjectContext context,
      AnalysisReportRepository reports,
      TransactionTemplate transactions,
      MetricsService metrics,
      Clock clock) {
    this.ai = ai;
    this.context = context;
    this.reports = reports;
    this.transactions = transactions;
    this.metrics = metrics;
    this.clock = clock;
  }

  /**
   * Reads the project's files now and queues the analysis.
   *
   * @param model model to use, or null for the one in the settings
   * @param onEvent progress events, on the inference lane's thread
   */
  public AiTicket<AnalysisReportInfo> analyze(
      UUID projectId, String model, Consumer<StreamEvent> onEvent) {
    ThreadGuard.requireNotUiThread("analyze project");
    return submit(projectId, context.prepare(projectId, model), false, onEvent);
  }

  AiTicket<AnalysisReportInfo> submit(
      UUID projectId,
      ProjectContext.Prepared prepared,
      boolean startsEngine,
      Consumer<StreamEvent> onEvent) {
    return ai.submit(
        Lane.INFERENCE,
        projectId,
        OPERATION_TYPE,
        prepared.model(),
        null,
        startsEngine,
        (client, operationId, events) -> {
          metrics.recordOperationContext(operationId, prepared.report());
          ResultEvent result =
              client.codeAnalysis(
                  new CodeAnalysisRequest(
                      operationId,
                      prepared.model(),
                      prepared.project().name(),
                      prepared.context(),
                      prepared.contextWindow(),
                      null),
                  events);
          CodeAnalysisResult analysis = EngineContract.payload(result, CodeAnalysisResult.class);
          AnalysisReportInfo saved =
              store(projectId, operationId, result, analysis, prepared.report());
          metrics.recordMilestoneOnce(MetricsService.MILESTONE_FIRST_ANALYSIS);
          return saved;
        },
        onEvent);
  }

  /** The project's reports, newest first. */
  public List<AnalysisReportInfo> reports(UUID projectId) {
    ThreadGuard.requireNotUiThread("read analysis reports");
    return transactions.execute(status ->
        reports.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
            .map(AnalysisService::toInfo)
            .toList());
  }

  /** The report an analysis ended with. */
  Optional<AnalysisReportInfo> ofOperation(UUID operationId) {
    return transactions.execute(
        status -> reports.findFirstByOperationId(operationId).map(AnalysisService::toInfo));
  }

  /** The newest report only: older reports are neither read nor parsed. */
  public Optional<AnalysisReportInfo> latest(UUID projectId) {
    ThreadGuard.requireNotUiThread("read analysis report");
    return transactions.execute(status ->
        reports.findFirstByProjectIdOrderByCreatedAtDesc(projectId).map(AnalysisService::toInfo));
  }

  private AnalysisReportInfo store(
      UUID projectId,
      UUID operationId,
      ResultEvent result,
      CodeAnalysisResult analysis,
      ContextPackage.Report report) {
    AnalysisReport saved =
        transactions.execute(status ->
            reports.saveAndFlush(
                new AnalysisReport(
                    UUID.randomUUID(),
                    projectId,
                    operationId,
                    clock.instant(),
                    result.provenance().model(),
                    result.provenance().promptVersion(),
                    EngineContract.JSON.writeValueAsString(analysis),
                    EngineContract.JSON.writeValueAsString(report))));
    return toInfo(saved);
  }

  private static AnalysisReportInfo toInfo(AnalysisReport report) {
    return new AnalysisReportInfo(
        report.id(),
        report.projectId(),
        report.operationId(),
        report.createdAt(),
        report.model(),
        report.promptVersion(),
        EngineContract.JSON.readValue(report.result(), CodeAnalysisResult.class),
        EngineContract.JSON.readValue(report.contextReport(), ContextPackage.Report.class));
  }
}
