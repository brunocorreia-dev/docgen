package io.github.brunocorreiadev.docgen.backend.workspace;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathPolicy;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException.Reason;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, lists, opens, configures and removes projects (EP02-T04).
 *
 * <p>A project only records where the user's repository is. Removing a project deletes DocGen's own
 * records (the project, its settings, its operation history and its finished tasks) and never
 * touches the repository on disk.
 */
@Service
public class ProjectService {

  /** Longest project name, in characters (matches the database column). */
  public static final int MAX_NAME_LENGTH = 100;

  private final ProjectRepository projects;
  private final RepositoryPathPolicy pathPolicy;
  private final ActiveTasks activeTasks;
  private final MetricsService metrics;
  private final Clock clock;

  ProjectService(
      ProjectRepository projects,
      RepositoryPathPolicy pathPolicy,
      ActiveTasks activeTasks,
      MetricsService metrics,
      Clock clock) {
    this.projects = projects;
    this.pathPolicy = pathPolicy;
    this.activeTasks = activeTasks;
    this.metrics = metrics;
    this.clock = clock;
  }

  /**
   * Registers a repository as a new project.
   *
   * @param name the project's name, or null for the name of the repository's directory (after
   *     symbolic links are resolved, so every client derives the same name for the same folder)
   * @throws io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException if the path is
   *     refused by the {@link RepositoryPathPolicy}
   * @throws WorkspaceException if the name is invalid or the repository is already a project
   */
  @Transactional
  public ProjectInfo create(String name, String repositoryPath) {
    ThreadGuard.requireNotUiThread("create project");
    // A name the caller chose is checked before the disk is touched; a derived one can only be
    // checked after the path is resolved.
    String chosenName = name == null ? null : validName(name);
    Path realPath;
    try {
      realPath = pathPolicy.validate(repositoryPath);
    } catch (RepositoryPathException e) {
      metrics.recordFriction("PATH_" + e.problem().name());
      throw e;
    }
    if (projects.existsByRepositoryPath(realPath.toString())) {
      throw new WorkspaceException(Reason.REPOSITORY_ALREADY_REGISTERED, realPath.toString());
    }
    String validName = chosenName != null ? chosenName : validName(directoryName(realPath));
    Project project =
        new Project(UUID.randomUUID(), validName, realPath.toString(), clock.instant());
    ProjectInfo saved = projects.save(project).toInfo();
    metrics.recordMilestoneOnce(MetricsService.MILESTONE_PROJECT_CREATED);
    return saved;
  }

  /** All projects, by name. */
  @Transactional(readOnly = true)
  public List<ProjectInfo> list() {
    ThreadGuard.requireNotUiThread("list projects");
    return projects.findAllByOrderByNameAscCreatedAtAsc().stream().map(Project::toInfo).toList();
  }

  /**
   * One page of projects, filtered and ordered as the query says.
   *
   * <p>The filter and the order run in memory: a user registers tens of projects, not thousands,
   * and the name order ignores case the same way on every database.
   */
  @Transactional(readOnly = true)
  public ProjectPage page(ProjectQuery query) {
    ThreadGuard.requireNotUiThread("list projects");
    Comparator<ProjectCursor.Position> order = ProjectCursor.order(query);
    String filter =
        query.nameContains() == null ? null : query.nameContains().toLowerCase(Locale.ROOT);
    ProjectCursor.Position after =
        query.cursor() == null ? null : ProjectCursor.decode(query, query.cursor());

    List<ProjectInfo> matching =
        projects.findAll().stream()
            .map(Project::toInfo)
            .filter(p -> filter == null || p.name().toLowerCase(Locale.ROOT).contains(filter))
            .filter(p -> after == null || order.compare(position(query, p), after) > 0)
            .sorted(Comparator.comparing(p -> position(query, p), order))
            .toList();

    if (matching.size() <= query.limit()) {
      return new ProjectPage(matching, null);
    }
    List<ProjectInfo> items = matching.subList(0, query.limit());
    return new ProjectPage(items, ProjectCursor.encode(query, items.getLast()));
  }

  /** Number of registered projects, for status reports. */
  @Transactional(readOnly = true)
  public long count() {
    ThreadGuard.requireNotUiThread("count projects");
    return projects.count();
  }

  /** The project and whether its repository is still there and readable. */
  @Transactional(readOnly = true)
  public OpenedProject open(UUID id) {
    ThreadGuard.requireNotUiThread("open project");
    Project project = find(id);
    return new OpenedProject(project.toInfo(), statusOf(Path.of(project.repositoryPath())));
  }

  @Transactional
  public ProjectInfo rename(UUID id, String newName) {
    ThreadGuard.requireNotUiThread("rename project");
    Project project = find(id);
    project.rename(validName(newName), clock.instant());
    return project.toInfo();
  }

  /**
   * Changes the name, the write permission or both in one transaction (the API's {@code PATCH}). A
   * null argument leaves that value as it is.
   */
  @Transactional
  public ProjectInfo update(UUID id, String newName, Boolean repositoryWriteAllowed) {
    ThreadGuard.requireNotUiThread("update project");
    Project project = find(id);
    if (newName != null) {
      project.rename(validName(newName), clock.instant());
    }
    if (repositoryWriteAllowed != null) {
      project.allowRepositoryWrite(repositoryWriteAllowed, clock.instant());
    }
    return project.toInfo();
  }

  /** Allows or forbids DocGen to write into the project's repository (off by default). */
  @Transactional
  public ProjectInfo setRepositoryWriteAllowed(UUID id, boolean allowed) {
    ThreadGuard.requireNotUiThread("configure project");
    Project project = find(id);
    project.allowRepositoryWrite(allowed, clock.instant());
    return project.toInfo();
  }

  /**
   * Deletes the project with its settings, operation history and tasks (database cascade). The
   * repository on disk is not touched.
   *
   * @throws WorkspaceException {@code PROJECT_HAS_ACTIVE_TASKS} while a task of the project is not
   *     over: the cascade would delete it mid-flight, so the user cancels it first
   */
  @Transactional
  public void remove(UUID id) {
    ThreadGuard.requireNotUiThread("remove project");
    Project project = find(id);
    if (activeTasks.exist(id)) {
      throw new WorkspaceException(Reason.PROJECT_HAS_ACTIVE_TASKS, String.valueOf(id));
    }
    projects.delete(project);
  }

  private Project find(UUID id) {
    return projects
        .findById(id)
        .orElseThrow(() -> new WorkspaceException(Reason.PROJECT_NOT_FOUND, String.valueOf(id)));
  }

  private static ProjectCursor.Position position(ProjectQuery query, ProjectInfo project) {
    return ProjectCursor.Position.of(query, project);
  }

  /** The directory's name; a file system root has none, so its path is the name. */
  private static String directoryName(Path directory) {
    Path fileName = directory.getFileName();
    return fileName != null ? fileName.toString() : directory.toString();
  }

  static String validName(String name) {
    String trimmed = name == null ? "" : name.strip();
    if (trimmed.isEmpty()
        || trimmed.length() > MAX_NAME_LENGTH
        || trimmed.chars().anyMatch(Character::isISOControl)) {
      throw new WorkspaceException(Reason.INVALID_NAME, String.valueOf(name));
    }
    return trimmed;
  }

  private static RepositoryStatus statusOf(Path repository) {
    if (!Files.isDirectory(repository)) {
      return RepositoryStatus.MISSING;
    }
    return Files.isReadable(repository)
        ? RepositoryStatus.AVAILABLE
        : RepositoryStatus.NOT_READABLE;
  }
}
