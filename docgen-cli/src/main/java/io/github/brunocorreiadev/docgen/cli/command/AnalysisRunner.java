package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisService;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import io.github.brunocorreiadev.docgen.cli.core.LocalGateway;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/**
 * Runs the AI analysis of a project in this process, for {@code docgen analyze} and {@code docgen
 * architecture --summary}: one analysis, one place where its checks and its cancellation live.
 */
final class AnalysisRunner {

  /**
   * @param project the project the reference meant
   * @param report the analysis, already stored in the project's history
   */
  record Analysis(ProjectView project, AnalysisReportInfo report) {}

  private final CliContext context;

  AnalysisRunner(CliContext context) {
    this.context = context;
  }

  /**
   * @param reference the project as the user typed it, or null for the current directory's
   * @param model the {@code --model} option, or null for the model of the settings
   */
  Analysis run(String reference, String model) {
    CoreAccess core = context.core();
    // Cheap checks first: a missing model or an unknown project must not wait for the engine.
    String chosenModel = chooseModel(core.service(ProjectContext.class), model);
    // The analysis runs only in this process (it streams the engine's events), so it resolves the
    // project over the local Core even when the gateway of other commands is a server.
    ProjectView project =
        new ProjectResolver(new LocalGateway(core), context.workingDirectory()).resolve(reference);
    SystemCheck.requireEngine(context);

    context.output().notice("Analyzing " + project.name() + " with " + chosenModel + "...");
    return new Analysis(
        project,
        await(core, project, chosenModel, new AnalyzeCommand.ProgressPrinter(context.output())));
  }

  /**
   * The model given with {@code --model}, else the one in the settings. The CLI has no settings
   * command yet (it comes with the configuration endpoints), so the hint points at the option.
   */
  private static String chooseModel(ProjectContext projectContext, String model) {
    try {
      return projectContext.model(model);
    } catch (IllegalStateException e) {
      throw CliException.usage(
          "No model chosen for the analysis.",
          "Pass one with --model <name>; 'ollama list' shows the models you have.");
    } catch (IllegalArgumentException e) {
      throw CliException.usage("Invalid model name: " + model, "Use the name 'ollama list' shows.");
    }
  }

  /**
   * Queues the analysis and waits for it. Ctrl+C asks the Core to cancel it: a queued operation
   * ends at once, a running one when the engine stops it; either way the result completes with
   * {@code CANCELLED}.
   */
  private AnalysisReportInfo await(
      CoreAccess core, ProjectView project, String model, Consumer<StreamEvent> onEvent) {
    AiTicket<AnalysisReportInfo> ticket =
        core.service(AnalysisService.class).analyze(UUID.fromString(project.id()), model, onEvent);
    AiOperations ai = core.service(AiOperations.class);
    try (CliContext.Registration cancel =
        context.onInterrupt(() -> ai.cancel(ticket.operationId()))) {
      return ticket.result().join();
    } catch (CompletionException e) {
      // The Core's own exception (EngineException, EngineUnavailableException...) carries the
      // reason the error reporter knows how to explain.
      if (e.getCause() instanceof RuntimeException cause) {
        throw cause;
      }
      throw e;
    }
  }
}
