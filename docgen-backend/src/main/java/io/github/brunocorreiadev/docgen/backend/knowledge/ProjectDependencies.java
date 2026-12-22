package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The dependencies of a project, by the module that declares them.
 *
 * @param truncated whether a limit left something out of the map they come from
 */
public record ProjectDependencies(
    UUID projectId,
    Instant generatedAt,
    boolean stale,
    boolean truncated,
    List<ProjectMap.Module> modules) {

  public ProjectDependencies {
    modules = List.copyOf(modules);
  }
}
