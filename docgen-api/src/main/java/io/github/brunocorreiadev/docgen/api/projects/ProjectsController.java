package io.github.brunocorreiadev.docgen.api.projects;

import io.github.brunocorreiadev.docgen.api.error.ApiException;
import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import io.github.brunocorreiadev.docgen.api.model.InspectionView;
import io.github.brunocorreiadev.docgen.api.model.ProjectCreate;
import io.github.brunocorreiadev.docgen.api.model.ProjectPageView;
import io.github.brunocorreiadev.docgen.api.model.ProjectUpdate;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInspectionService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectQuery;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The {@code Projects} resources: the same Core services as {@code docgen project}, so a project
 * registered from the CLI is the same one the GUI lists.
 *
 * <p>Parameter limits are the contract's and are checked here, before the Core, so a bad request
 * answers with the offending field; the Core checks again because the CLI calls it directly.
 * Refusals from the Core become contract codes in {@code CoreProblemHandler}.
 */
@RestController
@RequestMapping("/api/v1/projects")
class ProjectsController {

  private final ProjectService projects;
  private final ProjectInspectionService inspections;

  ProjectsController(ProjectService projects, ProjectInspectionService inspections) {
    this.projects = projects;
    this.inspections = inspections;
  }

  @GetMapping
  ProjectPageView list(
      @RequestParam(required = false) @Size(max = 1024) String cursor,
      @RequestParam(defaultValue = "25") @Min(1) @Max(100) int limit,
      @RequestParam(defaultValue = "name")
          @Pattern(
              regexp = "name|createdAt|updatedAt",
              message = "must be one of: name, createdAt, updatedAt")
          String sort,
      @RequestParam(defaultValue = "asc")
          @Pattern(regexp = "asc|desc", message = "must be asc or desc")
          String order,
      @RequestParam(required = false) @Size(max = 100) String q) {
    ProjectQuery.Sort by =
        switch (sort) {
          case "createdAt" -> ProjectQuery.Sort.CREATED_AT;
          case "updatedAt" -> ProjectQuery.Sort.UPDATED_AT;
          default -> ProjectQuery.Sort.NAME;
        };
    ProjectQuery query = new ProjectQuery(by, order.equals("desc"), q, limit, cursor);
    return ProjectPageView.of(projects.page(query));
  }

  /** 201 with the new project and its URL in {@code Location}. */
  @PostMapping
  ResponseEntity<ProjectView> register(@Valid @RequestBody ProjectCreate body) {
    ProjectInfo created = projects.create(body.name(), body.path());
    return ResponseEntity.created(URI.create("/api/v1/projects/" + created.id()))
        .body(ProjectView.of(created));
  }

  @GetMapping("/{projectId}")
  ProjectView get(@PathVariable UUID projectId) {
    return ProjectView.of(projects.open(projectId).project());
  }

  @PatchMapping("/{projectId}")
  ProjectView update(@PathVariable UUID projectId, @Valid @RequestBody ProjectUpdate body) {
    if (body.isEmpty()) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "Send at least one field: name or repositoryWriteAllowed.");
    }
    return ProjectView.of(projects.update(projectId, body.name(), body.repositoryWriteAllowed()));
  }

  /** Removes DocGen's records of the project; the repository on disk is never touched. */
  @DeleteMapping("/{projectId}")
  ResponseEntity<Void> remove(@PathVariable UUID projectId) {
    projects.remove(projectId);
    return ResponseEntity.noContent().build();
  }

  /**
   * Walks the repository and summarises what DocGen may read. A repository that is gone is not an
   * error: the answer is 200 with {@code repositoryStatus} {@code MISSING} or {@code NOT_READABLE}
   * and no files, so the GUI can show it next to the project.
   */
  @GetMapping("/{projectId}/inspection")
  InspectionView inspect(@PathVariable UUID projectId) {
    return InspectionView.of(inspections.inspect(projectId));
  }
}
