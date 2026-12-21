package io.github.brunocorreiadev.docgen.backend.workspace;

import java.util.UUID;

/**
 * Whether a project still has work in progress, so it must not be removed yet.
 *
 * <p>The tasks package depends on this one (a task belongs to a project), so it implements this
 * port instead of {@link ProjectService} calling the task service: the dependency keeps one
 * direction. Without the check, removing a project would silently delete its running tasks through
 * the database cascade.
 */
public interface ActiveTasks {

  /** True while one of the project's tasks is in a state that is not final. */
  boolean exist(UUID projectId);
}
