package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AnalysisNarrative;
import io.github.brunocorreiadev.docgen.backend.knowledge.Architecture;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap;
import java.util.List;
import java.util.Objects;

/**
 * The {@code Architecture} schema: the map of a project and, when there is one, what the latest AI
 * analysis says about it.
 *
 * <p>Modules carry the links between them and only the number of external dependencies: a client
 * can draw the graph from this document, and asks for the full list ({@link DependencyListView})
 * when it needs one.
 *
 * <p>Names, titles and the narrative are untrusted text, from the repository's files and the model.
 */
public record ArchitectureView(
    String projectId,
    String generatedAt,
    boolean stale,
    boolean truncated,
    int files,
    long bytes,
    List<ModuleView> modules,
    List<LanguageView> languages,
    List<TechnologyView> technologies,
    List<EntryPointView> entryPoints,
    List<DocumentView> documentation,
    AnalysisSummaryView analysis) {

  public static ArchitectureView of(Architecture architecture) {
    ProjectMap map = architecture.map();
    return new ArchitectureView(
        architecture.projectId().toString(),
        architecture.generatedAt().toString(),
        architecture.stale(),
        map.truncated(),
        map.files(),
        map.bytes(),
        map.modules().stream().map(ModuleView::of).toList(),
        map.languages().stream()
            .map(l -> new LanguageView(l.name(), l.files(), l.bytes()))
            .toList(),
        map.technologies().stream().map(t -> new TechnologyView(t.name(), t.evidence())).toList(),
        map.entryPoints().stream()
            .map(e -> new EntryPointView(e.kind().name(), e.name(), e.path(), e.module()))
            .toList(),
        map.documentation().stream()
            .map(d -> new DocumentView(d.kind().name(), d.path(), d.title()))
            .toList(),
        architecture.analysis().map(AnalysisSummaryView::of).orElse(null));
  }

  /**
   * The {@code Module} schema.
   *
   * @param manifest identifies the module inside the project
   * @param internalDependencies manifests of the project's own modules this one uses, no repeats
   */
  public record ModuleView(
      String manifest,
      String directory,
      String ecosystem,
      String name,
      String version,
      String parent,
      int files,
      List<String> internalDependencies,
      int externalDependencies,
      boolean partial,
      String error) {

    static ModuleView of(ProjectMap.Module module) {
      return new ModuleView(
          module.manifest(),
          module.directory(),
          module.ecosystem().name(),
          module.name(),
          module.version(),
          module.parent(),
          module.files(),
          module.dependencies().stream()
              .map(ProjectMap.Dependency::module)
              .filter(Objects::nonNull)
              .distinct()
              .sorted()
              .toList(),
          (int) module.dependencies().stream().filter(d -> d.module() == null).count(),
          module.partial(),
          module.error());
    }
  }

  public record LanguageView(String name, int files, long bytes) {}

  public record TechnologyView(String name, List<String> evidence) {}

  public record EntryPointView(String kind, String name, String path, String module) {}

  public record DocumentView(String kind, String path, String title) {}

  /** The {@code AnalysisSummary} schema: what the model wrote, with its own date. */
  public record AnalysisSummaryView(
      String id,
      String createdAt,
      String model,
      String summary,
      String architecture,
      List<ComponentView> components,
      List<String> observations) {

    static AnalysisSummaryView of(AnalysisReportInfo report) {
      AnalysisNarrative narrative = report.result().narrative();
      return new AnalysisSummaryView(
          report.id().toString(),
          report.createdAt().toString(),
          report.model(),
          narrative.summary(),
          narrative.architecture(),
          orEmpty(narrative.components()).stream()
              .map(c -> new ComponentView(c.name(), c.description(), orEmpty(c.paths())))
              .toList(),
          orEmpty(narrative.observations()));
    }

    /** The engine may leave a list out of a stored report; the contract always has it. */
    private static <T> List<T> orEmpty(List<T> list) {
      return list == null ? List.of() : list;
    }
  }

  public record ComponentView(String name, String description, List<String> paths) {}
}
