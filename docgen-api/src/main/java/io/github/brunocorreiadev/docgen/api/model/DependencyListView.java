package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectDependencies;
import java.util.List;

/** The {@code DependencyList} schema: every dependency the manifests declare. */
public record DependencyListView(
    String projectId,
    String generatedAt,
    boolean stale,
    boolean truncated,
    List<DependencyView> dependencies) {

  public static DependencyListView of(ProjectDependencies found) {
    return new DependencyListView(
        found.projectId().toString(),
        found.generatedAt().toString(),
        found.stale(),
        found.truncated(),
        found.modules().stream()
            .flatMap(module ->
                module.dependencies().stream()
                    .map(d ->
                        new DependencyView(
                            module.manifest(), d.name(), d.version(), d.scope(), d.module())))
            .toList());
  }

  /**
   * The {@code Dependency} schema.
   *
   * @param module manifest that declares it
   * @param target manifest of the project's own module it names, or null for an external one
   */
  public record DependencyView(
      String module, String name, String version, String scope, String target) {}
}
