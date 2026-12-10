package io.github.brunocorreiadev.docgen.backend.workspace;

/** A project and the current state of its repository. */
public record OpenedProject(ProjectInfo project, RepositoryStatus repositoryStatus) {}
