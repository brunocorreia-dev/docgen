package io.github.brunocorreiadev.docgen.backend.workspace;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathPolicy;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException.Reason;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, lists, opens, configures and removes projects (EP02-T04).
 *
 * <p>A project only records where the user's repository is. Removing a project deletes DocGen's own
 * records (the project, its settings and its operation history) and never touches the repository on
 * disk.
 */
@Service
public class ProjectService {

  /** Longest project name, in characters (matches the database column). */
  public static final int MAX_NAME_LENGTH = 100;

  private final ProjectRepository projects;
  private final RepositoryPathPolicy pathPolicy;
  private final MetricsService metrics;
  private final Clock clock;

  ProjectService(
      ProjectRepository projects,
      RepositoryPathPolicy pathPolicy,
      MetricsService metrics,
      Clock clock) {
    this.projects = projects;
    this.pathPolicy = pathPolicy;
    this.metrics = metrics;
    this.clock = clock;
  }

  /**
   * Registers a repository as a new project.
   *
   * @throws io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException if the path is
   *     refused by the {@link RepositoryPathPolicy}
   * @throws WorkspaceException if the name is invalid or the repository is already a project
   */
  @Transactional
  public ProjectInfo create(String name, String repositoryPath) {
    ThreadGuard.requireNotUiThread("create project");
    String validName = validName(name);
    String realPath;
    try {
      realPath = pathPolicy.validate(repositoryPath).toString();
    } catch (RepositoryPathException e) {
      metrics.recordFriction("PATH_" + e.problem().name());
      throw e;
    }
    if (projects.existsByRepositoryPath(realPath)) {
      throw new WorkspaceException(Reason.REPOSITORY_ALREADY_REGISTERED, realPath);
    }
    Project project = new Project(UUID.randomUUID(), validName, realPath, clock.instant());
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

  /** Allows or forbids DocGen to write into the project's repository (off by default). */
  @Transactional
  public ProjectInfo setRepositoryWriteAllowed(UUID id, boolean allowed) {
    ThreadGuard.requireNotUiThread("configure project");
    Project project = find(id);
    project.allowRepositoryWrite(allowed, clock.instant());
    return project.toInfo();
  }

  /**
   * Deletes the project with its settings and operation history (database cascade). The repository
   * on disk is not touched.
   */
  @Transactional
  public void remove(UUID id) {
    ThreadGuard.requireNotUiThread("remove project");
    projects.delete(find(id));
  }

  private Project find(UUID id) {
    return projects
        .findById(id)
        .orElseThrow(() -> new WorkspaceException(Reason.PROJECT_NOT_FOUND, String.valueOf(id)));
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
