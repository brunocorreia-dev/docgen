package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisService;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AnalysisNarrative;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProjectFacts;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import io.github.brunocorreiadev.docgen.cli.core.LocalGateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import io.github.brunocorreiadev.docgen.cli.view.AnalysisView;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * {@code docgen analyze}: the technical report of a project (B2-T9), from the Core's existing
 * {@link AnalysisService}.
 *
 * <p>The steps are the desktop's: the file guardian builds the context (ignored, sensitive and
 * oversized files are left out, secrets are redacted), the engine combines its analyzers' facts
 * with the model's narrative, and the report is stored with the list of files sent and left out.
 * The command prints that list too, so the user always sees what reached the model.
 *
 * <p>Ctrl+C cancels the analysis in the engine and the command ends with 130; the operation is
 * recorded as cancelled.
 */
@Command(
    name = "analyze",
    description = {
      "Analyze a project with the AI model: summary, architecture, components and observations.",
      "Only files that pass the file guardian are sent, with secrets redacted; the report lists"
          + " them. The report is stored in the project's history.",
      "Needs the engine and a model provider (Ollama). Ctrl+C cancels the analysis."
    })
public final class AnalyzeCommand implements Callable<Integer> {

  @Parameters(
      arity = "0..1",
      paramLabel = "<project>",
      description =
          "Id, start of the id, name or directory of the project (default: the project of the"
              + " current directory).")
  String reference;

  @Option(
      names = "--model",
      paramLabel = "<name>",
      description = "Model to use, as Ollama names it (default: the model chosen in the settings).")
  String model;

  private final CliContext context;

  AnalyzeCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    CoreAccess core = context.core();
    // Cheap checks first: a missing model or an unknown project must not wait for the engine.
    String chosenModel = chooseModel(core.service(ProjectContext.class));
    // analyze runs only in this process (it streams the engine's events), so it resolves the
    // project over the local Core even when the gateway of other commands is a server.
    ProjectView project =
        new ProjectResolver(new LocalGateway(core), context.workingDirectory()).resolve(reference);
    SystemCheck.requireEngine(context);

    Output output = context.output();
    output.notice("Analyzing " + project.name() + " with " + chosenModel + "...");
    AnalysisReportInfo report = run(core, project, chosenModel, new ProgressPrinter(output));

    if (output.json()) {
      output.json(AnalysisView.of(report));
    } else {
      print(output, project, report);
    }
    return ExitCodes.OK;
  }

  /**
   * The model given with {@code --model}, else the one in the settings. The CLI has no settings
   * command yet (it comes with the configuration endpoints), so the hint points at the option.
   */
  private String chooseModel(ProjectContext projectContext) {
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
  private AnalysisReportInfo run(
      CoreAccess core, ProjectView project, String chosenModel, Consumer<StreamEvent> onEvent) {
    AiTicket<AnalysisReportInfo> ticket =
        core.service(AnalysisService.class)
            .analyze(UUID.fromString(project.id()), chosenModel, onEvent);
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

  private static void print(Output output, ProjectView project, AnalysisReportInfo report) {
    AnalysisNarrative narrative = report.result().narrative();
    output.field("Project", project.name() + " (" + project.id() + ")");
    output.field("Model", report.model());
    output.field("Report", report.id() + " (" + report.createdAt() + ")");

    // The narrative is model output about untrusted files: Output makes every line safe.
    section(output, "Summary");
    output.block(narrative.summary());
    section(output, "Architecture");
    output.block(narrative.architecture());
    if (narrative.components() != null && !narrative.components().isEmpty()) {
      section(output, "Components");
      narrative
          .components()
          .forEach(component -> {
            output.line(Style.BOLD, "- " + component.name());
            output.block(indent(component.description()));
            if (component.paths() != null && !component.paths().isEmpty()) {
              output.line("    " + String.join(", ", component.paths()));
            }
          });
    }
    if (narrative.observations() != null && !narrative.observations().isEmpty()) {
      section(output, "Observations");
      narrative.observations().forEach(observation -> output.block("- " + observation));
    }

    printFacts(output, report.result().facts());
    printContext(output, report.context(), report.result().chunks());
  }

  private static void printFacts(Output output, ProjectFacts facts) {
    if (facts == null) {
      return;
    }
    if (facts.languages() != null && !facts.languages().isEmpty()) {
      section(output, "Languages");
      output.table(
          List.of("LANGUAGE", "FILES", "LINES"),
          facts.languages().stream()
              .map(l -> List.of(l.name(), Integer.toString(l.files()), Integer.toString(l.lines())))
              .toList());
    }
    if (facts.technologies() != null && !facts.technologies().isEmpty()) {
      section(output, "Technologies");
      output.line(
          facts.technologies().stream()
              .map(technology -> technology.name())
              .collect(Collectors.joining(", ")));
    }
    if (facts.manifests() != null && !facts.manifests().isEmpty()) {
      section(output, "Manifests");
      facts
          .manifests()
          .forEach(manifest -> {
            String detail =
                manifest.error() != null
                    ? "unreadable: " + manifest.error()
                    : Formats.count(
                        manifest.dependencies() == null ? 0 : manifest.dependencies().size(),
                        "dependency",
                        "dependencies");
            output.line("- " + manifest.path() + " (" + manifest.ecosystem() + "): " + detail);
          });
    }
  }

  /** What reached the model and what did not: the user must always be able to see it (T-03). */
  /** Rows listed per table; the JSON output always has every file. */
  static final int LISTED = 20;

  /**
   * What left the machine and what did not (threat model T-03): every file sent, with the secrets
   * redacted from it, and every path held back, with the reason. A large repository lists the first
   * {@value #LISTED} of each; the JSON output has them all.
   */
  static void printContext(Output output, ContextPackage.Report context, int chunks) {
    section(output, "Sent to the model");
    output.field(
        "Included",
        Formats.count(context.included().size(), "file")
            + ", "
            + Formats.bytes(context.bytes())
            + (chunks > 1 ? ", summarized in " + chunks + " parts" : ""));
    output.field("Redacted", Formats.count(context.redactions(), "secret"));
    output.field("Excluded", Formats.count(context.excluded().size(), "path"));
    if (context.truncated()) {
      output.warn("A limit left readable files out of the analysis.");
    }
    List<ContextPackage.IncludedFile> sent =
        context.included().stream()
            .sorted(Comparator.comparing(ContextPackage.IncludedFile::path))
            .toList();
    printListed(
        output,
        List.of("SENT", "SIZE", "SECRETS REDACTED"),
        sent.stream()
            .map(file ->
                List.of(
                    file.path(), Formats.bytes(file.bytes()), Integer.toString(file.redactions())))
            .toList());
    printListed(
        output,
        List.of("EXCLUDED", "BECAUSE"),
        context.excluded().stream()
            .sorted(Comparator.comparing(ExcludedEntry::path))
            .map(entry -> List.of(entry.path(), entry.reason().name()))
            .toList());
  }

  private static void printListed(Output output, List<String> header, List<List<String>> rows) {
    if (rows.isEmpty()) {
      return;
    }
    output.line();
    output.table(header, rows.subList(0, Math.min(rows.size(), LISTED)));
    if (rows.size() > LISTED) {
      output.line("... and " + (rows.size() - LISTED) + " more; '--output json' lists them all.");
    }
  }

  private static void section(Output output, String title) {
    output.line();
    output.line(Style.BOLD, title);
  }

  private static String indent(String text) {
    return text == null
        ? null
        : text.lines().map(line -> "    " + line).collect(Collectors.joining("\n"));
  }

  /**
   * Prints the engine's progress on standard error, one line per stage (and per 10 % of a stage
   * that reports a percentage), so a long analysis shows it is alive without flooding the terminal.
   * Called on the AI lane's thread.
   */
  static final class ProgressPrinter implements Consumer<StreamEvent> {

    private static final Map<String, String> STAGES =
        Map.of(
            "extracting_facts", "Reading the project's facts",
            "summarizing", "Summarizing files that do not fit at once",
            "combining_summaries", "Combining the summaries",
            "generating", "Writing the report",
            "retrying_invalid_output", "The model's answer was invalid; asking again",
            "validating", "Checking the answer",
            // The engine's heartbeat when the model has been silent for a while, such as when
            // Ollama loads it into memory: it tells the user DocGen has not hung.
            "waiting_for_model", "Waiting for the model");

    private final Output output;
    private String lastStage;
    private long lastTenth = -1;

    ProgressPrinter(Output output) {
      this.output = output;
    }

    @Override
    public synchronized void accept(StreamEvent event) {
      if (!(event instanceof ProgressEvent progress)) {
        return;
      }
      long tenth = progress.percent() == null ? -1 : (long) (progress.percent() / 10);
      if (progress.stage().equals(lastStage) && tenth == lastTenth) {
        return;
      }
      lastStage = progress.stage();
      lastTenth = tenth;
      output.notice(label(progress));
    }

    static String label(ProgressEvent progress) {
      // An unknown stage (a newer engine) still reads as words.
      String label = STAGES.getOrDefault(progress.stage(), progress.stage().replace('_', ' '));
      return progress.percent() == null
          ? label + "..."
          : label + "... " + Math.round(progress.percent()) + "%";
    }
  }
}
