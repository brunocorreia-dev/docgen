package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.NoteView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * {@code docgen project recent}: the projects by their latest change.
 *
 * <p>DocGen does not record when a project is opened, so no date here is called one of use: each is
 * the date of a record that exists, and the list says of which.
 */
@Command(
    name = "recent",
    description = {
      "List the projects by the latest change of a task, of a note or of the project itself, and say"
          + " which it was.",
      "DocGen does not record when you open a project, so this is not a list of what you opened."
    })
final class ProjectRecentCommand implements Callable<Integer> {

  private static final int TITLE_COLUMN = 50;

  @Option(
      names = "--limit",
      paramLabel = "<n>",
      defaultValue = "10",
      description = "Most projects to show (default: 10).")
  int limit;

  private final CliContext context;

  ProjectRecentCommand(CliContext context) {
    this.context = context;
  }

  /** What changed. */
  enum Kind {
    TASK,
    NOTE,
    PROJECT_CHANGED,
    PROJECT_REGISTERED
  }

  /**
   * @param id of the task or the note; null for a change of the project itself
   * @param title of the note, or the first line of the request of the task
   */
  record Change(Kind kind, String at, String id, String title) {}

  record RecentProject(ProjectView project, Change latestChange) {}

  @Override
  public Integer call() {
    if (limit < 1) {
      throw CliException.usage("--limit must be at least 1.", null);
    }
    List<RecentProject> recent = find(context.gateway(), limit);
    Output output = context.output();
    if (output.json()) {
      output.json(recent);
      return ExitCodes.OK;
    }
    if (recent.isEmpty()) {
      output.line("No projects yet. Register one with 'docgen project add <path>'.");
      return ExitCodes.OK;
    }
    output.table(
        List.of("ID", "NAME", "LATEST CHANGE", "OF", "PATH"),
        recent.stream()
            .map(r ->
                List.of(
                    Formats.shortId(r.project().id()),
                    r.project().name(),
                    TaskFormats.time(r.latestChange().at()),
                    text(r.latestChange()),
                    r.project().repositoryPath()))
            .toList());
    return ExitCodes.OK;
  }

  static List<RecentProject> find(Gateway gateway, int limit) {
    return gateway.projects().stream()
        .map(project -> new RecentProject(project, latestChange(gateway, project)))
        .sorted(
            Comparator.comparing((RecentProject r) -> Instant.parse(r.latestChange().at()))
                .reversed())
        .limit(limit)
        .toList();
  }

  private static Change latestChange(Gateway gateway, ProjectView project) {
    UUID id = UUID.fromString(project.id());
    Stream<Change> tasks =
        gateway.tasks(new Gateway.TaskFilter(id, Set.of(), true, true, 1, null)).items().stream()
            .map(ProjectRecentCommand::of);
    Stream<Change> notes =
        gateway.notes(new Gateway.NoteFilter(id, null, null, 1, null)).items().stream()
            .map(ProjectRecentCommand::of);
    boolean changed = !project.updatedAt().equals(project.createdAt());
    Change itself =
        new Change(
            changed ? Kind.PROJECT_CHANGED : Kind.PROJECT_REGISTERED,
            project.updatedAt(),
            null,
            null);
    return Stream.of(tasks, notes, Stream.of(itself))
        .flatMap(records -> records)
        .max(Comparator.comparing(found -> Instant.parse(found.at())))
        .orElse(itself);
  }

  private static Change of(TaskView task) {
    return new Change(
        Kind.TASK,
        task.updatedAt(),
        task.id(),
        TaskFormats.firstLine(task.request(), TITLE_COLUMN));
  }

  private static Change of(NoteView note) {
    return new Change(Kind.NOTE, note.updatedAt(), note.id(), note.title());
  }

  static String text(Change last) {
    return switch (last.kind()) {
      case TASK -> "task " + Formats.shortId(last.id()) + ": " + last.title();
      case NOTE ->
          "note "
              + Formats.shortId(last.id())
              + ": "
              + TaskFormats.firstLine(last.title(), TITLE_COLUMN);
      case PROJECT_CHANGED -> "the project was changed";
      case PROJECT_REGISTERED -> "the project was registered";
    };
  }
}
