package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ArchitectureView;
import io.github.brunocorreiadev.docgen.api.model.CommandPolicyView;
import io.github.brunocorreiadev.docgen.api.model.InspectionView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/**
 * {@code docgen project summary}: one project on one screen, from the inspection, the architecture
 * map, the declared commands and the tasks. It needs neither the engine nor a model.
 */
@Command(
    name = "summary",
    description = {
      "Show one project at a glance: files, technologies, modules, documentation, what DocGen may"
          + " do in it, and its last tasks.",
      "Works without the engine and without a model."
    })
final class ProjectSummaryCommand implements Callable<Integer> {

  private static final int LAST_TASKS = 5;
  private static final int NAMED = 6;
  private static final int REQUEST_COLUMN = 60;

  @Parameters(
      arity = "0..1",
      paramLabel = "<project>",
      description =
          "Id, start of the id, name or directory of the project (default: the project of the"
              + " current directory).")
  String reference;

  private final CliContext context;

  ProjectSummaryCommand(CliContext context) {
    this.context = context;
  }

  /**
   * The documents of the API that the summary is made of.
   *
   * @param architecture null when the repository is not there and no map was made of it before
   * @param lastTasks the latest change first
   */
  record Summary(
      ProjectView project,
      InspectionView inspection,
      ArchitectureView architecture,
      CommandPolicyView commands,
      List<TaskView> lastTasks) {}

  @Override
  public Integer call() {
    Gateway gateway = context.gateway();
    ProjectView project =
        new ProjectResolver(gateway, context.workingDirectory()).resolve(reference);
    UUID id = UUID.fromString(project.id());
    Summary summary =
        new Summary(
            project,
            gateway.inspect(id),
            architecture(gateway, id),
            gateway.commands(id),
            gateway
                .tasks(new Gateway.TaskFilter(id, Set.of(), true, true, LAST_TASKS, null))
                .items());
    Output output = context.output();
    if (output.json()) {
      output.json(summary);
    } else {
      print(output, summary);
    }
    return ExitCodes.OK;
  }

  /** A repository that is gone is a state to report, as in {@code docgen project inspect}. */
  private ArchitectureView architecture(Gateway gateway, UUID id) {
    try {
      return gateway.architecture(id, false);
    } catch (RuntimeException e) {
      if (context.explain(e).code().equals("REPOSITORY_UNAVAILABLE")) {
        return null;
      }
      throw e;
    }
  }

  private static void print(Output output, Summary summary) {
    ProjectView project = summary.project();
    InspectionView inspection = summary.inspection();
    output.field("Project", project.name() + " (" + project.id() + ")");
    output.field("Repository", project.repositoryPath());
    boolean available = inspection.repositoryStatus().equals(RepositoryStatus.AVAILABLE.name());
    if (available) {
      output.field(
          "Files",
          Formats.count(inspection.includedFiles(), "file")
              + " DocGen may read, "
              + Formats.bytes(inspection.includedBytes())
              + "; "
              + Formats.count(inspection.excluded().total(), "path")
              + " left out");
    } else {
      output.field("Files", "the repository is " + inspection.repositoryStatus());
    }
    if (summary.architecture() != null) {
      print(output, summary.architecture());
    }
    output.field("Writes", ProjectCommand.writes(project));
    output.field("Commands", commands(summary.commands()));

    output.line();
    if (summary.lastTasks().isEmpty()) {
      output.line("No task yet.");
    } else {
      output.line(Style.BOLD, "Last tasks");
      output.table(
          List.of("ID", "STATE", "UPDATED", "REQUEST"),
          summary.lastTasks().stream()
              .map(task ->
                  List.of(
                      Formats.shortId(task.id()),
                      TaskFormats.state(task),
                      TaskFormats.time(task.updatedAt()),
                      TaskFormats.firstLine(task.request(), REQUEST_COLUMN)))
              .toList());
    }
    if (!available) {
      output.warn(
          "The repository is not at this path or cannot be read. Put it back, or register the"
              + " new place with 'docgen project add <path>'.");
    } else if (inspection.truncated()) {
      output.warn("A limit stopped the count early: the repository has more files than shown.");
    }
  }

  private static void print(Output output, ArchitectureView map) {
    if (map.stale()) {
      output.field("Map of", TaskFormats.time(map.generatedAt()) + ", the last one DocGen made");
    }
    output.field(
        "Languages",
        named(
            map.languages(),
            language -> language.name() + " (" + Formats.count(language.files(), "file") + ")"));
    output.field("Technologies", named(map.technologies(), ArchitectureView.TechnologyView::name));
    output.field("Modules", named(map.modules(), ArchitectureView.ModuleView::name));
    output.field("Documentation", named(map.documentation(), ArchitectureView.DocumentView::path));
  }

  /**
   * The first few by name and how many more there are; {@code docgen architecture} has them all.
   */
  private static <T> String named(List<T> items, Function<T, String> name) {
    if (items.isEmpty()) {
      return "none found";
    }
    String first = items.stream().limit(NAMED).map(name).collect(Collectors.joining(", "));
    return items.size() > NAMED ? first + " and " + (items.size() - NAMED) + " more" : first;
  }

  private static String commands(CommandPolicyView policy) {
    if (policy.commands().isEmpty()) {
      return "none declared: DocGen runs nothing of this project";
    }
    String names = named(policy.commands(), CommandPolicyView.CommandView::name);
    return policy.enabled() ? "on: " + names : "off: DocGen runs none of " + names;
  }
}
