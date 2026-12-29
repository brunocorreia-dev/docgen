package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.InspectionView;
import io.github.brunocorreiadev.docgen.api.model.ProjectPageView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.SnippetResultView;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetQuery;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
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
      ProjectRecentCommand.class,
      ProjectSummaryCommand.class,
      ProjectCommand.Inspect.class,
      ProjectCommand.Search.class,
      ProjectCommand.AllowWrites.class,
      ProjectCommand.DenyWrites.class,
      ProjectCommandsCommand.class
    })
public final class ProjectCommand implements Callable<Integer> {

  private static final String PROJECT_DESCRIPTION =
      "Id, start of the id, name or directory of the project (default: the project of the current"
          + " directory).";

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
      // The Core validates the path (exists, readable, not a system or DocGen directory), stores
      // its real path and, without --name, names the project after it; the CLI only turns "." into
      // an absolute path first.
      ProjectView project = context.gateway().addProject(name, directory.toString());

      Output output = context.output();
      if (output.json()) {
        output.json(project);
      } else {
        output.line(Style.GREEN, "Registered project " + project.name());
        output.field("Id", project.id());
        output.field("Repository", project.repositoryPath());
        output.field("Writes", writes(project));
        output.line();
        output.line("Next: docgen project inspect " + Formats.shortId(project.id()));
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen project allow-writes [<project>]}. */
  @Command(
      name = "allow-writes",
      description = {
        "Let DocGen write into a project's repository, which 'docgen execute' needs.",
        "Every change is still shown as a diff and asked before it is written."
      })
  static final class AllowWrites implements Callable<Integer> {

    @Parameters(arity = "0..1", paramLabel = "<project>", description = PROJECT_DESCRIPTION)
    String reference;

    private final CliContext context;

    AllowWrites(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      return writes(context, reference, true);
    }
  }

  /** {@code docgen project deny-writes [<project>]}. */
  @Command(name = "deny-writes", description = "Make DocGen only read a project's repository.")
  static final class DenyWrites implements Callable<Integer> {

    @Parameters(arity = "0..1", paramLabel = "<project>", description = PROJECT_DESCRIPTION)
    String reference;

    private final CliContext context;

    DenyWrites(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      return writes(context, reference, false);
    }
  }

  private static int writes(CliContext context, String reference, boolean allowed) {
    Gateway gateway = context.gateway();
    ProjectView found = new ProjectResolver(gateway, context.workingDirectory()).resolve(reference);
    ProjectView project = gateway.allowWrites(UUID.fromString(found.id()), allowed);
    Output output = context.output();
    if (output.json()) {
      output.json(project);
      return ExitCodes.OK;
    }
    output.line(Style.GREEN, "Changed project " + project.name());
    output.field("Repository", project.repositoryPath());
    output.field("Writes", writes(project));
    return ExitCodes.OK;
  }

  static String writes(ProjectView project) {
    return project.repositoryWriteAllowed()
        ? "allowed: every change is shown and asked before it is written"
        : "not allowed: DocGen only reads this repository";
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
      List<ProjectView> projects = context.gateway().projects();
      Output output = context.output();
      if (output.json()) {
        // Every project in one page: the CLI has no paging for projects, so no cursor either.
        output.json(new ProjectPageView(projects, null));
      } else if (projects.isEmpty()) {
        output.line("No projects yet.");
        output.line("Register one with: docgen project add <path>");
      } else {
        output.table(
            List.of("ID", "NAME", "REPOSITORY"),
            projects.stream()
                .map(p -> List.of(Formats.shortId(p.id()), p.name(), p.repositoryPath()))
                .toList());
      }
      return ExitCodes.OK;
    }
  }

  /**
   * {@code docgen project search <words>...}: what an agent would receive for the same words. The
   * budget option exists so the user can see it for a model with a smaller or larger context.
   */
  @Command(
      name = "search",
      description = {
        "Find the parts of a project's files that match some words, best first.",
        "Ignored and sensitive files are not searched, and secrets are replaced before the search."
      })
  static final class Search implements Callable<Integer> {

    @Parameters(
        paramLabel = "<words>",
        arity = "1..*",
        description = "What to look for: words, names of the code or a whole request.")
    List<String> words;

    @Option(
        names = "--project",
        paramLabel = "<project>",
        description =
            "Id, start of the id, name or directory of the project (default: the project of the"
                + " current directory).")
    String project;

    @Option(
        names = "--limit",
        paramLabel = "<n>",
        defaultValue = "" + SnippetQuery.DEFAULT_LIMIT,
        description =
            "Most parts to show, 1 to " + SnippetQuery.MAX_LIMIT + " (default: ${DEFAULT-VALUE}).")
    int limit;

    @Option(
        names = "--max-tokens",
        paramLabel = "<n>",
        defaultValue = "" + SnippetQuery.DEFAULT_TOKENS,
        description =
            "Most tokens the parts take together, "
                + SnippetQuery.MIN_TOKENS
                + " to "
                + SnippetQuery.MAX_TOKENS
                + " (default: ${DEFAULT-VALUE}).")
    int maxTokens;

    private final CliContext context;

    Search(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      String text = String.join(" ", words).strip();
      if (text.isEmpty()) {
        throw CliException.usage("The search text is empty.", null);
      }
      if (text.length() > SnippetQuery.MAX_TEXT_LENGTH) {
        throw CliException.usage(
            "The search text is longer than " + SnippetQuery.MAX_TEXT_LENGTH + " characters.",
            null);
      }
      checkRange("--limit", limit, 1, SnippetQuery.MAX_LIMIT);
      checkRange("--max-tokens", maxTokens, SnippetQuery.MIN_TOKENS, SnippetQuery.MAX_TOKENS);
      Gateway gateway = context.gateway();
      ProjectView found = new ProjectResolver(gateway, context.workingDirectory()).resolve(project);
      SnippetResultView result =
          gateway.searchSnippets(UUID.fromString(found.id()), text, limit, maxTokens);

      Output output = context.output();
      if (output.json()) {
        output.json(result);
        return ExitCodes.OK;
      }
      if (result.partial()) {
        output.warn("The repository is too large to be searched whole.");
      }
      if (result.snippets().isEmpty()) {
        output.line("Nothing in the project matches.");
        return ExitCodes.OK;
      }
      for (SnippetResultView.SnippetView snippet : result.snippets()) {
        output.line(
            Style.BOLD,
            snippet.path()
                + ":"
                + snippet.startLine()
                + "-"
                + snippet.endLine()
                + (snippet.label() == null ? "" : "  " + snippet.label()));
        output.block(TaskFormats.indent(snippet.text()));
        output.line();
      }
      output.line(
          Formats.count(result.snippets().size(), "part")
              + ", about "
              + Formats.count(result.tokens(), "token"));
      return ExitCodes.OK;
    }

    private static void checkRange(String option, int value, int min, int max) {
      if (value < min || value > max) {
        throw CliException.usage(option + " must be between " + min + " and " + max + ".", null);
      }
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
      Gateway gateway = context.gateway();
      ProjectView project =
          new ProjectResolver(gateway, context.workingDirectory()).resolve(reference);
      InspectionView inspection = gateway.inspect(UUID.fromString(project.id()));

      Output output = context.output();
      if (output.json()) {
        output.json(inspection);
        return ExitCodes.OK;
      }
      output.field("Project", project.name() + " (" + project.id() + ")");
      output.field("Repository", project.repositoryPath());
      output.field("Writes", writes(project));
      if (!inspection.repositoryStatus().equals(RepositoryStatus.AVAILABLE.name())) {
        // A moved repository is a state to report, not a failure of the command: the API answers
        // 200 with the same status, and the exit code stays 0 so scripts can read the JSON.
        output.field("Status", inspection.repositoryStatus());
        output.warn(
            inspection.repositoryStatus().equals(RepositoryStatus.MISSING.name())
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
                .map(e -> List.of(e.getKey(), Integer.toString(e.getValue())))
                .toList());
      }
      return ExitCodes.OK;
    }
  }
}
