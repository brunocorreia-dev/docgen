package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;

/** The {@code Project} schema. */
public record ProjectView(
    String id,
    String name,
    String repositoryPath,
    boolean repositoryWriteAllowed,
    String createdAt,
    String updatedAt) {

  public static ProjectView of(ProjectInfo project) {
    return new ProjectView(
        project.id().toString(),
        project.name(),
        project.repositoryPath().toString(),
        project.repositoryWriteAllowed(),
        project.createdAt().toString(),
        project.updatedAt().toString());
  }
}
