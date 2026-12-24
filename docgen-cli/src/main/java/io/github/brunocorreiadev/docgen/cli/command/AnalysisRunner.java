package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.AnalysisReportView;
import io.github.brunocorreiadev.docgen.api.model.AnalysisView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisException;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisRuns;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;

/**
 * Runs the AI analysis of a project for {@code docgen analyze} and {@code docgen architecture
 * --summary}: one analysis, one place where its checks and its cancellation live.
 *
 * <p>The analysis is asked for and then followed through the gateway, in this process or in a
 * running server alike. Without a server it ends with the command, so Ctrl+C cancels it; with one,
 * Ctrl+C only stops waiting, as for a task.
 */
final class AnalysisRunner {

  private static final Duration LOCAL_PAUSE = Duration.ofMillis(250);
  private static final Duration SERVER_PAUSE = Duration.ofMillis(500);

  /**
   * @param project the project the reference meant
   * @param report the analysis, already stored in the project's history
   */
  record Analysis(ProjectView project, AnalysisReportView report) {}

  private final CliContext context;

  AnalysisRunner(CliContext context) {
    this.context = context;
  }

  /**
   * @param reference the project as the user typed it, or null for the current directory's
   * @param model the {@code --model} option, or null for the model of the settings
   */
  Analysis run(String reference, String model) {
    Gateway gateway = context.gateway();
    boolean here = gateway.server().isEmpty();
    if (here) {
      // Cheap checks first: a missing model or an unknown project must not wait for the engine. A
      // server does the same, and starts its own engine.
      context.core().service(AnalysisRuns.class).model(model);
    }
    ProjectView project =
        new ProjectResolver(gateway, context.workingDirectory()).resolve(reference);
    if (here) {
      SystemCheck.requireEngine(context);
    }
    UUID id = UUID.fromString(project.id());
    AnalysisView asked = gateway.analyze(id, model);
    context.output().notice("Analyzing " + project.name() + " with " + asked.model() + "...");
    return new Analysis(project, report(follow(gateway, here, asked)));
  }

  /** Stays until the analysis is over, telling what the engine does meanwhile. */
  private AnalysisView follow(Gateway gateway, boolean here, AnalysisView asked) {
    UUID project = UUID.fromString(asked.projectId());
    UUID analysis = UUID.fromString(asked.id());
    Runnable stop = () -> {};
    if (here) {
      stop = cancelling(project, analysis);
    } else {
      context.interruptNotice("Stopping...");
      context.interruptReport(
          "Stopped waiting for the analysis; the server goes on with it.",
          "See it later with 'docgen architecture'.");
    }
    var progress = new AnalyzeCommand.ProgressPrinter(context.output());
    try (CliContext.Registration registration = context.onInterrupt(stop)) {
      while (true) {
        AnalysisView now = gateway.analysis(project, analysis);
        if (OperationState.valueOf(now.state()).isFinal()) {
          return now;
        }
        if (!here) {
          context.checkInterrupted();
        }
        progress.show(now.progress());
        TaskFollower.pause(here ? LOCAL_PAUSE : SERVER_PAUSE);
      }
    }
  }

  /**
   * Cancels the analysis of this process: a queued one ends at once, a running one when the engine
   * stops it. The services are looked up now because the context opens nothing after Ctrl+C.
   */
  private Runnable cancelling(UUID project, UUID analysis) {
    AnalysisRuns runs = context.core().service(AnalysisRuns.class);
    return () -> {
      try {
        runs.cancel(project, analysis);
      } catch (AnalysisException alreadyOver) {
        // It ended while the user pressed Ctrl+C: there is nothing left to stop.
      }
    };
  }

  private AnalysisReportView report(AnalysisView over) {
    if (over.report() != null) {
      return over.report();
    }
    if (over.failure() != null) {
      throw failure(over.failure());
    }
    context.checkInterrupted();
    throw new CliException(
        ExitCodes.CONFLICT, "INVALID_STATE", "The analysis was cancelled.", null);
  }

  /** The Core's own exception for this failure, which the error reporter knows how to explain. */
  private static RuntimeException failure(AnalysisView.FailureView failure) {
    if (failure.code().equals(AiOperations.ENGINE_UNAVAILABLE)) {
      return new EngineUnavailableException(failure.message());
    }
    return Arrays.stream(ErrorCode.values())
        .filter(code -> code.name().equals(failure.code()))
        .findFirst()
        .<RuntimeException>map(code -> new EngineException(code, failure.message()))
        .orElseGet(() ->
            new CliException(
                ExitCodes.FAILURE,
                failure.code(),
                "The analysis failed: " + failure.message(),
                "Run the command again."));
  }
}
