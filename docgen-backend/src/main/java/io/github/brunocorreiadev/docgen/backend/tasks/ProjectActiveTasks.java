package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.workspace.ActiveTasks;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tells the project service which projects still have a task that is not over.
 *
 * <p>Reads the repository directly, not {@link TaskService}: the task service depends on the
 * project service, and this check runs inside the project's removal.
 */
@Component
class ProjectActiveTasks implements ActiveTasks {

  private final TaskRepository tasks;

  ProjectActiveTasks(TaskRepository tasks) {
    this.tasks = tasks;
  }

  @Override
  @Transactional(readOnly = true)
  public boolean exist(UUID projectId) {
    return tasks.existsByProjectIdAndStateNotIn(projectId, TaskState.finalStates());
  }
}
