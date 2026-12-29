package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ArchitectureView;
import io.github.brunocorreiadev.docgen.api.model.ArchitectureView.AnalysisSummaryView;
import io.github.brunocorreiadev.docgen.api.model.ArchitectureView.ModuleView;
import io.github.brunocorreiadev.docgen.api.model.DependencyListView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * {@code docgen architecture}: what a project is made of (B6-T3). The map needs neither the engine
 * nor a model; {@code --summary} runs the analysis of {@code docgen analyze} first, and the command
 * then shows its narrative next to the map.
 */
@Command(
    name = "architecture",
    description = {
      "Show the modules of a project, how they depend on each other, its technologies, entry points"
          + " and documentation.",
      "Works without the engine and without a model. The latest analysis of 'docgen analyze' is"
          + " shown with it; --summary runs a new one first."
    })
public final class ArchitectureCommand implements Callable<Integer> {

  /** Rows shown per table; the JSON output always has everything. */
  static final int LISTED = 30;

  @Parameters(
      arity = "0..1",
      paramLabel = "<project>",
      description =
          "Id, start of the id, name or directory of the project (default: the project of the"
              + " current directory).")
  String reference;

  @Option(
      names = "--dependencies",
      description = "List every dependency the manifests declare instead of the map.")
  boolean dependencies;

  @Option(
      names = "--refresh",
      description = "Compute the map again even if no file seems to have changed.")
  boolean refresh;

  @Option(
      names = "--summary",
      description = "Run the AI analysis first. Needs the engine and a model provider (Ollama).")
  boolean summary;

  @Option(
      names = "--model",
      paramLabel = "<name>",
      description = "Model for --summary (default: the model chosen in the settings).")
  String model;

  @Option(names = "--export", paramLabel = "<file>", description = ExportFile.DESCRIPTION)
  Path export;

  private final CliContext context;

  ArchitectureCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    if (model != null && !summary) {
      throw CliException.usage("--model only applies to --summary.", "Add --summary.");
    }
    if (summary && dependencies) {
      throw CliException.usage("--summary and --dependencies cannot be used together.", null);
    }
    if (export != null && dependencies) {
      throw CliException.usage(
          "--export writes the map, not the list of --dependencies.",
          "Leave --dependencies out, or keep the list with '-o json'.");
    }
    ExportFile file = export == null ? null : ExportFile.of(context, export);
    Gateway gateway = context.gateway();
    ProjectView project =
        summary
            ? new AnalysisRunner(context).run(reference, model).project()
            : new ProjectResolver(gateway, context.workingDirectory()).resolve(reference);
    UUID id = UUID.fromString(project.id());
    Output output = context.output();
    ArchitectureView architecture = null;
    if (!dependencies || refresh) {
      architecture = gateway.architecture(id, refresh);
    }
    if (dependencies) {
      DependencyListView list = gateway.dependencies(id);
      if (output.json()) {
        output.json(list);
      } else {
        print(output, project, list);
      }
    } else if (output.json()) {
      output.json(architecture);
    } else {
      print(output, project, architecture);
    }
    if (file != null) {
      ArchitectureView map = architecture;
      Path written = file.write(map, () -> ArchitectureMarkdown.of(project, map));
      output.notice("Written to " + written + ".");
    }
    return ExitCodes.OK;
  }

  private static void head(
      Output output, ProjectView project, String generatedAt, boolean stale, boolean truncated) {
    output.field("Project", project.name() + " (" + project.id() + ")");
    output.field("Repository", project.repositoryPath());
    output.field("Map of", generatedAt);
    if (stale) {
      output.warn("The repository is not available now: this is the last map DocGen made of it.");
    }
    if (truncated) {
      output.warn("A limit left part of the repository out of the map.");
    }
  }

  private static void print(Output output, ProjectView project, DependencyListView list) {
    head(output, project, list.generatedAt(), list.stale(), list.truncated());
    output.line();
    if (list.dependencies().isEmpty()) {
      output.line("No manifest declares a dependency.");
      return;
    }
    output.table(
        List.of("DECLARED IN", "DEPENDENCY", "VERSION", "SCOPE", "MODULE OF THIS PROJECT"),
        list.dependencies().stream()
            .map(d ->
                List.of(
                    d.module(),
                    d.name(),
                    dash(d.version()),
                    dash(d.scope()),
                    d.target() == null ? "" : d.target()))
            .toList());
  }

  private static void print(Output output, ProjectView project, ArchitectureView architecture) {
    head(
        output,
        project,
        architecture.generatedAt(),
        architecture.stale(),
        architecture.truncated());
    output.field(
        "Files",
        Formats.count(architecture.files(), "file") + ", " + Formats.bytes(architecture.bytes()));

    printModules(output, architecture.modules());
    table(
        output,
        "Languages",
        List.of("LANGUAGE", "FILES", "SIZE"),
        architecture.languages(),
        l -> List.of(l.name(), Integer.toString(l.files()), Formats.bytes(l.bytes())));
    if (!architecture.technologies().isEmpty()) {
      section(output, "Technologies");
      output.line(
          architecture.technologies().stream()
              .map(ArchitectureView.TechnologyView::name)
              .collect(Collectors.joining(", ")));
    }
    table(
        output,
        "Entry points",
        List.of("KIND", "NAME", "PATH"),
        architecture.entryPoints(),
        e -> List.of(e.kind(), e.name(), e.path()));
    table(
        output,
        "Documentation",
        List.of("KIND", "PATH", "TITLE"),
        architecture.documentation(),
        d -> List.of(d.kind(), d.path(), d.title() == null ? "" : d.title()));
    printAnalysis(output, architecture.analysis());
  }

  private static void printModules(Output output, List<ModuleView> modules) {
    if (modules.isEmpty()) {
      section(output, "Modules");
      output.line("No build manifest found (Maven, Gradle, npm or Python).");
      return;
    }
    // Dependencies are shown by name: the manifest's path identifies, the name is what is read.
    Map<String, String> names =
        modules.stream().collect(Collectors.toMap(ModuleView::manifest, ModuleView::name));
    table(
        output,
        "Modules",
        List.of("MODULE", "MANIFEST", "VERSION", "FILES", "EXTERNAL", "DEPENDS ON"),
        modules,
        m ->
            List.of(
                m.name(),
                m.manifest(),
                dash(m.version()),
                Integer.toString(m.files()),
                m.externalDependencies() + (m.partial() ? "+" : ""),
                m.internalDependencies().stream()
                    .map(target -> names.getOrDefault(target, target))
                    .collect(Collectors.joining(", "))));
    if (modules.stream().anyMatch(ModuleView::partial)) {
      output.line("+ the build may add more: DocGen reads manifests and never runs them.");
    }
    modules.stream()
        .filter(m -> Objects.nonNull(m.error()))
        .forEach(m -> output.warn(m.manifest() + " could not be read: " + m.error()));
  }

  private static void printAnalysis(Output output, AnalysisSummaryView analysis) {
    section(output, "Analysis");
    if (analysis == null) {
      output.line("None yet. 'docgen architecture --summary --model <name>' writes one.");
      return;
    }
    // Model output about untrusted files: Output makes every line safe.
    output.line("By " + analysis.model() + " on " + analysis.createdAt());
    output.line();
    output.block(analysis.summary());
    output.line();
    output.block(analysis.architecture());
    analysis
        .components()
        .forEach(component -> {
          output.line();
          output.line(Style.BOLD, "- " + component.name());
          output.block(TaskFormats.indent(component.description()));
        });
    if (!analysis.observations().isEmpty()) {
      output.line();
      analysis.observations().forEach(observation -> output.block("- " + observation));
    }
  }

  private static <T> void table(
      Output output,
      String title,
      List<String> header,
      List<T> items,
      Function<T, List<String>> row) {
    if (items.isEmpty()) {
      return;
    }
    section(output, title);
    output.table(header, items.stream().limit(LISTED).map(row).toList());
    if (items.size() > LISTED) {
      output.line("... and " + (items.size() - LISTED) + " more; '--output json' lists them all.");
    }
  }

  private static void section(Output output, String title) {
    output.line();
    output.line(Style.BOLD, title);
  }

  private static String dash(String value) {
    return value == null ? "-" : value;
  }
}
