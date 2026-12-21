package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.api.model.InspectionView;
import io.github.brunocorreiadev.docgen.api.model.PlanView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.api.model.TaskPageView;
import io.github.brunocorreiadev.docgen.api.model.TaskTransitionView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What the commands ask of DocGen, answered with the documents of the API contract (D-30, ADR
 * 0013).
 *
 * <p>Two implementations sit behind it. {@link LocalGateway} calls the Core's services in this
 * process and maps their answers with the same {@code View.of} methods the API uses; {@link
 * RemoteGateway} sends the request to a running {@code docgen serve} and reads its JSON. Because
 * both answer in the API's schemas, a command prints the same text and the same JSON whichever side
 * did the work, and a refusal carries the same error code and exit code.
 *
 * <p>Commands that only make sense in this process ({@code init}, {@code analyze}, {@code serve})
 * use {@link io.github.brunocorreiadev.docgen.cli.CliContext#core()} instead.
 */
public interface Gateway extends AutoCloseable {

  /** Registers a repository; {@code name} may be null for the directory's name. */
  ProjectView addProject(String name, String path);

  /** Every project, ordered by name ignoring case, as {@code GET /projects} pages them. */
  List<ProjectView> projects();

  ProjectView project(UUID id);

  InspectionView inspect(UUID projectId);

  /** One page of tasks. */
  TaskPageView tasks(TaskFilter filter);

  /** Up to {@code limit} tasks whose id starts with {@code prefix}, for short ids. */
  List<TaskView> tasksByIdPrefix(String prefix, int limit);

  TaskView task(UUID id);

  /** The task's state changes, oldest first. */
  List<TaskTransitionView> transitions(UUID taskId);

  /** The latest version of the task's plan. */
  PlanView plan(UUID taskId);

  TaskView approvePlan(UUID taskId, int version);

  TaskView rejectPlan(UUID taskId, int version, String comment);

  TaskView cancel(UUID taskId);

  TaskView resume(UUID taskId);

  /** The status report, as it stands: the gateway starts nothing to check it. */
  StatusView status();

  /** Address of the server that does the work, or empty when the Core runs in this process. */
  Optional<String> server();

  /** Releases what the gateway holds of its own; the Core of this process is not its to close. */
  @Override
  void close();

  /**
   * The filter and the page of {@code docgen task list}, as the query parameters of {@code GET
   * /tasks}.
   *
   * @param projectId only this project's tasks, or null
   * @param states only these states; empty for all
   * @param byUpdated sort by update time instead of creation time
   * @param cursor the {@code nextCursor} of the previous page, or null for the first
   */
  record TaskFilter(
      UUID projectId,
      Set<TaskState> states,
      boolean byUpdated,
      boolean descending,
      int limit,
      String cursor) {

    public TaskFilter {
      states = states == null ? Set.of() : Set.copyOf(states);
    }
  }
}
