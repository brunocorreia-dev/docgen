package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInspection;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInspectionService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import io.github.brunocorreiadev.docgen.cli.view.InspectionView;
import io.github.brunocorreiadev.docgen.cli.view.ProjectPageView;
import io.github.brunocorreiadev.docgen.cli.view.ProjectView;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code docgen project}: the repositories DocGen knows. A project is a name and a local directory;
 * registering one reads nothing and DocGen never writes into it until writes are allowed.
 */
@Command(
    name = "project",
    description = "Register and inspect projects.",
    subcommands = {
      ProjectCommand.Add.class,
      ProjectCommand.ListProjects.class,
      ProjectCommand.Inspect.class
    })
public final class ProjectCommand implements Callable<Integer> {

  @Spec CommandSpec spec;

  /** {@code docgen project} alone shows its usage, like the root command. */
  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }

  /** {@code docgen project add [<path>] [--name <name>]}. */
  @Command(name = "add", description = "Register a local repository as a project.")
  static final class Add implements Callable<Integer> {

    @Parameters(
        arity = "0..1",
        paramLabel = "<path>",
        defaultValue = ".",
        description = "Directory of the repository (default: the current directory).")
    String path;

    @Option(
        names = "--name",
        paramLabel = "<name>",
        description = "Name of the project (default: the name of the directory).")
    String name;

    private final CliContext context;

    Add(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Path directory;
      try {
        directory = context.resolve(Path.of(path));
      } catch (InvalidPathException e) {
        throw CliException.usage("Not a valid path: " + path, null);
      }
      // The Core validates the path (exists, readable, not a system or DocGen directory) and stores
      // its real path; the CLI only turns "." into an absolute path first.
      ProjectInfo project =
          context
              .core()
              .service(ProjectService.class)
              .create(name != null ? name : defaultName(directory), directory.toString());

      Output output = context.output();
      if (output.json()) {
        output.json(ProjectView.of(project));
      } else {
        output.line(Style.GREEN, "Registered project " + project.name());
        output.field("Id", project.id().toString());
        output.field("Repository", project.repositoryPath().toString());
        output.field("Writes", "not allowed: DocGen only reads this repository");
        output.line();
        output.line("Next: docgen project inspect " + Formats.shortId(project.id()));
      }
      return ExitCodes.OK;
    }

    /** The directory name; the root of a file system has none, so its path is the name. */
    private static String defaultName(Path directory) {
      Path fileName = directory.getFileName();
      return fileName != null ? fileName.toString() : directory.toString();
    }
  }

  /** {@code docgen project list}. */
  @Command(name = "list", description = "List the registered projects.")
  static final class ListProjects implements Callable<Integer> {

    private final CliContext context;

    ListProjects(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      List<ProjectInfo> projects = context.core().service(ProjectService.class).list();
      Output output = context.output();
      if (output.json()) {
        output.json(ProjectPageView.of(projects));
      } else if (projects.isEmpty()) {
        output.line("No projects yet.");
        output.line("Register one with: docgen project add <path>");
      } else {
        output.table(
            List.of("ID", "NAME", "REPOSITORY"),
            projects.stream()
                .map(p -> List.of(Formats.shortId(p.id()), p.name(), p.repositoryPath().toString()))
                .toList());
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen project inspect [<project>]}. */
  @Command(
      name = "inspect",
      description = {
        "Show what DocGen may read in a project and what it leaves out, and why.",
        "Reads file names and sizes only: no content is read or sent anywhere."
      })
  static final class Inspect implements Callable<Integer> {

    @Parameters(
        arity = "0..1",
        paramLabel = "<project>",
        description =
            "Id, start of the id, name or directory of the project (default: the project of the"
                + " current directory).")
    String reference;

    private final CliContext context;

    Inspect(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      ProjectService projects = context.core().service(ProjectService.class);
      ProjectInfo project =
          new ProjectResolver(projects, context.workingDirectory()).resolve(reference);
      ProjectInspection inspection =
          context.core().service(ProjectInspectionService.class).inspect(project.id());

      Output output = context.output();
      if (output.json()) {
        output.json(InspectionView.of(inspection));
        return ExitCodes.OK;
      }
      output.field("Project", project.name() + " (" + project.id() + ")");
      output.field("Repository", project.repositoryPath().toString());
      if (inspection.repositoryStatus() != RepositoryStatus.AVAILABLE) {
        // A moved repository is a state to report, not a failure of the command: the API answers
        // 200 with the same status, and the exit code stays 0 so scripts can read the JSON.
        output.field("Status", inspection.repositoryStatus().name());
        output.warn(
            inspection.repositoryStatus() == RepositoryStatus.MISSING
                ? "The repository is no longer at this path. Was it moved or deleted?"
                : "The repository cannot be read. Check its permissions.");
        return ExitCodes.OK;
      }
      output.field(
          "Included",
          Formats.count(inspection.includedFiles(), "file")
              + ", "
              + Formats.bytes(inspection.includedBytes()));
      output.field("Excluded", Formats.count(inspection.excluded().total(), "path"));
      if (inspection.truncated()) {
        output.warn("A limit stopped the walk early: the repository has more files than shown.");
      }
      if (!inspection.extensions().isEmpty()) {
        output.line();
        output.table(
            List.of("EXTENSION", "FILES"),
            inspection.extensions().stream()
                .map(e ->
                    List.of(
                        e.extension().isEmpty() ? "(none)" : "." + e.extension(),
                        Integer.toString(e.files())))
                .toList());
      }
      if (!inspection.excluded().byReason().isEmpty()) {
        output.line();
        output.table(
            List.of("EXCLUDED BECAUSE", "PATHS"),
            inspection.excluded().byReason().entrySet().stream()
                .map(e -> List.of(e.getKey().name(), Integer.toString(e.getValue())))
                .toList());
      }
      return ExitCodes.OK;
    }
  }
}
