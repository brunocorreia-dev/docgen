package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.MemoryStatusView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.command.ProjectRecentCommand.RecentProject;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;

/**
 * {@code docgen workspace}: what there is and what waits for the user, over every project. It
 * decides and changes nothing; each line that waits names the command that goes on with it.
 */
@Command(
    name = "workspace",
    description = {
      "Show what waits for you, what stopped and can go on, the projects, the last tasks, the"
          + " memory, the engine and Ollama.",
      "Starts the engine for the check when one is configured."
    })
public final class WorkspaceCommand implements Callable<Integer> {

  private static final int LISTED = 5;
  private static final int REQUEST_COLUMN = 50;

  private final CliContext context;

  WorkspaceCommand(CliContext context) {
    this.context = context;
  }

  /**
   * The documents of the API that the view is made of.
   *
   * @param projects the latest change first
   * @param waiting tasks that wait for a decision, or with an approved plan to execute
   * @param resumable tasks that were interrupted, or that failed for a cause that can be fixed
   * @param lastTasks the latest change first, whatever their state
   */
  record Workspace(
      StatusView status,
      List<RecentProject> projects,
      List<TaskView> waiting,
      List<TaskView> resumable,
      List<TaskView> lastTasks,
      MemoryStatusView memory) {}

  @Override
  public Integer call() {
    Gateway gateway = context.gateway();
    if (gateway.server().isEmpty()) {
      SystemCheck.startEngine(context);
    }
    Workspace workspace =
        new Workspace(
            gateway.status(),
            ProjectRecentCommand.find(gateway, LISTED),
            tasks(gateway, running()).stream().filter(WorkspaceCommand::waits).toList(),
            tasks(gateway, Set.of(TaskState.FAILED)).stream()
                .filter(TaskFormats::canResume)
                .toList(),
            gateway.tasks(new Gateway.TaskFilter(null, Set.of(), true, true, LISTED, null)).items(),
            gateway.memoryStatus());
    Output output = context.output();
    if (output.json()) {
      output.json(workspace);
    } else {
      print(output, gateway, workspace);
    }
    return SystemCheck.exitCode(workspace.status());
  }

  private static Set<TaskState> running() {
    return EnumSet.complementOf(EnumSet.copyOf(TaskState.finalStates()));
  }

  /** One page, the largest: what waits longer than that is found with 'docgen task list'. */
  private static List<TaskView> tasks(Gateway gateway, Set<TaskState> states) {
    return gateway
        .tasks(new Gateway.TaskFilter(null, states, true, true, TaskQuery.MAX_LIMIT, null))
        .items();
  }

  private static void print(Output output, Gateway gateway, Workspace workspace) {
    SystemCheck.printOverall(output, "DocGen", workspace.status());
    Map<String, String> names =
        gateway.projects().stream().collect(Collectors.toMap(ProjectView::id, ProjectView::name));

    section(output, "Waiting for you");
    long proposed = workspace.memory().notes().proposed();
    if (!workspace.waiting().isEmpty()) {
      steps(output, workspace.waiting(), names);
    } else if (proposed == 0) {
      output.line("Nothing.");
    }
    if (proposed > 0) {
      output.line(
          Formats.count(proposed, "note")
              + " proposed for the memory: docgen memory list --pending");
    }
    if (!workspace.resumable().isEmpty()) {
      section(output, "Stopped, and can go on");
      steps(output, workspace.resumable(), names);
    }

    section(output, "Projects (" + workspace.status().projects() + ")");
    if (workspace.projects().isEmpty()) {
      output.line("None yet. Register one with 'docgen project add <path>'.");
    } else {
      output.table(
          List.of("ID", "NAME", "LATEST CHANGE", "OF"),
          workspace.projects().stream()
              .map(r ->
                  List.of(
                      Formats.shortId(r.project().id()),
                      r.project().name(),
                      TaskFormats.time(r.latestChange().at()),
                      ProjectRecentCommand.text(r.latestChange())))
              .toList());
    }

    if (!workspace.lastTasks().isEmpty()) {
      section(output, "Last tasks");
      output.table(
          List.of("ID", "PROJECT", "STATE", "UPDATED", "REQUEST"),
          workspace.lastTasks().stream()
              .map(task ->
                  List.of(
                      Formats.shortId(task.id()),
                      names.getOrDefault(task.projectId(), "(removed project)"),
                      TaskFormats.state(task),
                      TaskFormats.time(task.updatedAt()),
                      TaskFormats.firstLine(task.request(), REQUEST_COLUMN)))
              .toList());
    }

    section(output, "What DocGen depends on");
    SystemCheck.printComponents(output, workspace.status());
    if (gateway.server().isPresent()) {
      SystemCheck.explainServerEngine(output, workspace.status());
    }
    output.line();
    output.field("Memory", memory(workspace.memory()));
  }

  private static boolean waits(TaskView task) {
    return task.pendingApproval() != null || task.state().equals(TaskState.APPROVED.name());
  }

  private static void steps(Output output, List<TaskView> tasks, Map<String, String> names) {
    output.table(
        List.of("ID", "PROJECT", "STATE", "REQUEST", "GO ON WITH"),
        tasks.stream()
            .map(task ->
                List.of(
                    Formats.shortId(task.id()),
                    names.getOrDefault(task.projectId(), "(removed project)"),
                    TaskFormats.state(task),
                    TaskFormats.firstLine(task.request(), REQUEST_COLUMN),
                    goOn(task)))
            .toList());
  }

  /** The command that shows what to decide, or that takes the task up again. */
  private static String goOn(TaskView task) {
    String id = Formats.shortId(task.id());
    if (TaskFormats.awaitsPlan(task)) {
      return "docgen plan show " + id;
    }
    return waits(task) ? "docgen execute " + id : "docgen task resume " + id;
  }

  private static void section(Output output, String title) {
    output.line();
    output.line(Style.BOLD, title);
  }

  private static String memory(MemoryStatusView memory) {
    String notes = Formats.count(memory.notes().active(), "note");
    if (memory.vault() == null) {
      return notes + ", kept in DocGen's database";
    }
    return notes
        + ", vault "
        + memory.vault().path()
        + (memory.vault().available() ? "" : " (cannot be reached)");
  }
}
