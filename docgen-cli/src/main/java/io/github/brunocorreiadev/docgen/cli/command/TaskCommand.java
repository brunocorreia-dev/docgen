package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.TaskPageView;
import io.github.brunocorreiadev.docgen.api.model.TaskTransitionView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskPage;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskTransitionInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code docgen task}: follow and steer the engineering tasks of the projects (B3-T6).
 *
 * <p>Every subcommand calls the same {@link TaskService} the API will call (D-28), so a task looks
 * and behaves the same in the terminal and in the GUI. Tasks are created by {@code docgen plan
 * "<request>"}, which arrives with the Planner (B7).
 */
@Command(
    name = "task",
    description = "List, inspect, cancel and resume tasks.",
    subcommands = {
      TaskCommand.ListTasks.class,
      TaskCommand.Show.class,
      TaskCommand.History.class,
      TaskCommand.Cancel.class,
      TaskCommand.Resume.class
    })
public final class TaskCommand implements Callable<Integer> {

  /** Characters of the request shown in {@code task list}. */
  private static final int REQUEST_COLUMN = 60;

  @Spec CommandSpec spec;

  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }

  /** The {@code <task>} parameter, the same for every subcommand. */
  static final String TASK_DESCRIPTION =
      "Id of the task, or its first " + TaskResolver.MIN_PREFIX + "+ characters.";

  /** Names of the projects, for tables that show many tasks. */
  private static Map<UUID, String> projectNames(CliContext context) {
    return context.core().service(ProjectService.class).list().stream()
        .collect(Collectors.toMap(ProjectInfo::id, ProjectInfo::name));
  }

  private static String projectName(CliContext context, UUID projectId) {
    return projectNames(context).getOrDefault(projectId, "(removed project)");
  }

  /** {@code docgen task list}: one page of tasks, newest first by default. */
  @Command(name = "list", description = "List tasks, one page at a time.")
  static final class ListTasks implements Callable<Integer> {

    /** Sort keys; lower case in the help text, either case on the command line. */
    enum SortKey {
      CREATED,
      UPDATED;

      @Override
      public String toString() {
        return name().toLowerCase(Locale.ROOT);
      }
    }

    /** Sort direction, as the API's {@code order} parameter. */
    enum Order {
      ASC,
      DESC;

      @Override
      public String toString() {
        return name().toLowerCase(Locale.ROOT);
      }
    }

    @Option(
        names = "--project",
        paramLabel = "<project>",
        description = "Only the tasks of this project: id, start of the id, name or directory.")
    String project;

    @Option(
        names = "--state",
        paramLabel = "<state>",
        split = ",",
        description = "Only tasks in these states (repeat or separate with commas).")
    List<TaskState> states;

    @Option(
        names = "--sort",
        paramLabel = "<key>",
        defaultValue = "created",
        description = "Sort by ${COMPLETION-CANDIDATES} time (default: ${DEFAULT-VALUE}).")
    SortKey sort;

    @Option(
        names = "--order",
        paramLabel = "<order>",
        defaultValue = "desc",
        description = "${COMPLETION-CANDIDATES} (default: ${DEFAULT-VALUE}, newest first).")
    Order order;

    @Option(
        names = "--limit",
        paramLabel = "<n>",
        defaultValue = "25",
        description = "Tasks per page, 1 to 100 (default: ${DEFAULT-VALUE}).")
    int limit;

    @Option(
        names = "--cursor",
        paramLabel = "<cursor>",
        description = "Next page, as printed by the previous page. Keep the same options.")
    String cursor;

    private final CliContext context;

    ListTasks(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      TaskQuery query =
          TaskQuery.firstPage()
              .withLimit(limit)
              .withOrder(
                  sort == SortKey.UPDATED ? TaskQuery.Sort.UPDATED_AT : TaskQuery.Sort.CREATED_AT,
                  order == Order.DESC)
              .after(cursor);
      if (states != null && !states.isEmpty()) {
        query = query.withStates(EnumSet.copyOf(states));
      }
      if (project != null) {
        ProjectService projects = context.core().service(ProjectService.class);
        query =
            query.withProject(
                new ProjectResolver(projects, context.workingDirectory()).resolve(project).id());
      }
      TaskPage page = context.core().service(TaskService.class).list(query);

      Output output = context.output();
      if (output.json()) {
        output.json(TaskPageView.of(page));
        return ExitCodes.OK;
      }
      if (page.items().isEmpty()) {
        output.line(cursor == null ? "No tasks." : "No more tasks.");
        return ExitCodes.OK;
      }
      Map<UUID, String> names = projectNames(context);
      output.table(
          List.of("ID", "STATE", "PROJECT", "UPDATED", "REQUEST"),
          page.items().stream()
              .map(t ->
                  List.of(
                      Formats.shortId(t.id()),
                      TaskFormats.state(t),
                      names.getOrDefault(t.projectId(), "(removed)"),
                      TaskFormats.time(t.updatedAt()),
                      TaskFormats.firstLine(t.request(), REQUEST_COLUMN)))
              .toList());
      if (page.nextCursor() != null) {
        output.line();
        // The cursor is base64url: safe to print and to paste into a shell without quotes.
        output.line("More tasks: repeat the command with --cursor " + page.nextCursor());
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen task show <task>}. */
  @Command(name = "show", description = "Show a task: state, progress, failure and request.")
  static final class Show implements Callable<Integer> {

    @Parameters(paramLabel = "<task>", description = TASK_DESCRIPTION)
    String reference;

    private final CliContext context;

    Show(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      TaskInfo task =
          new TaskResolver(context.core().service(TaskService.class)).resolve(reference);
      Output output = context.output();
      if (output.json()) {
        output.json(TaskView.of(task));
        return ExitCodes.OK;
      }
      TaskFormats.details(output, task, projectName(context, task.projectId()));
      TaskFormats.next(output, task);
      return ExitCodes.OK;
    }
  }

  /** {@code docgen task history <task>}: every state change, oldest first. */
  @Command(name = "history", description = "Show every state change of a task, oldest first.")
  static final class History implements Callable<Integer> {

    @Parameters(paramLabel = "<task>", description = TASK_DESCRIPTION)
    String reference;

    private final CliContext context;

    History(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      TaskService tasks = context.core().service(TaskService.class);
      TaskInfo task = new TaskResolver(tasks).resolve(reference);
      List<TaskTransitionInfo> transitions = tasks.transitions(task.id());
      Output output = context.output();
      if (output.json()) {
        output.json(transitions.stream().map(TaskTransitionView::of).toList());
        return ExitCodes.OK;
      }
      output.table(
          List.of("AT", "FROM", "TO", "BY", "REASON"),
          transitions.stream()
              .map(t ->
                  List.of(
                      TaskFormats.time(t.at()),
                      t.from() == null ? "-" : t.from().name(),
                      t.to().name(),
                      t.actor().name(),
                      t.reason() == null ? "" : TaskFormats.firstLine(t.reason(), 80)))
              .toList());
      return ExitCodes.OK;
    }
  }

  /** {@code docgen task cancel <task>}: final, so it asks first. */
  @Command(
      name = "cancel",
      description = {
        "Cancel a task. A cancelled task cannot be resumed.",
        "Asks for confirmation; --yes confirms in advance."
      })
  static final class Cancel implements Callable<Integer> {

    @Parameters(paramLabel = "<task>", description = TASK_DESCRIPTION)
    String reference;

    private final CliContext context;

    Cancel(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      TaskService tasks = context.core().service(TaskService.class);
      TaskInfo task = new TaskResolver(tasks).resolve(reference);
      String id = Formats.shortId(task.id());
      if (task.state().isFinal()) {
        // Checked before asking: a question whose answer cannot change anything is noise.
        throw new CliException(
            ExitCodes.CONFLICT,
            "INVALID_STATE",
            "Task " + id + " is already " + task.state() + ": there is nothing to cancel.",
            null);
      }
      // Cancelling cannot be undone (CANCELLED is final), so it is confirmed like any destructive
      // operation (§13); unlike a plan approval, --yes may confirm it in advance.
      if (!context.confirm("Cancel task " + id + " (" + task.state() + ")? It cannot be undone.")) {
        throw notConfirmed();
      }
      TaskInfo cancelled = tasks.cancel(task.id());
      Output output = context.output();
      if (output.json()) {
        output.json(TaskView.of(cancelled));
      } else {
        output.line(Style.GREEN, "Cancelled task " + id + ".");
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen task resume <task>}: only after an interruption (D-42). */
  @Command(
      name = "resume",
      description = {
        "Resume a task interrupted by a crash or a shutdown.",
        "Files the task changed before stopping are checked first; if any changed since, the task"
            + " stays as it is and the files are listed."
      })
  static final class Resume implements Callable<Integer> {

    @Parameters(paramLabel = "<task>", description = TASK_DESCRIPTION)
    String reference;

    private final CliContext context;

    Resume(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      TaskService tasks = context.core().service(TaskService.class);
      TaskInfo task = new TaskResolver(tasks).resolve(reference);
      TaskInfo resumed = tasks.resume(task.id());
      Output output = context.output();
      if (output.json()) {
        output.json(TaskView.of(resumed));
        return ExitCodes.OK;
      }
      output.line(
          Style.GREEN,
          "Resumed task "
              + Formats.shortId(resumed.id())
              + ": now "
              + resumed.state()
              + ", "
              + TaskFormats.progress(resumed.progress())
              + ".");
      return ExitCodes.OK;
    }
  }

  /** The answer to a confirmation was no: nothing changed, and scripts can tell. */
  static CliException notConfirmed() {
    return new CliException(
        ExitCodes.APPROVAL_REQUIRED, "APPROVAL_REQUIRED", "Not confirmed: nothing changed.", null);
  }
}
