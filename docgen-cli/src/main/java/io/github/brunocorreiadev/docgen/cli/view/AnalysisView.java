package io.github.brunocorreiadev.docgen.cli.view;

import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import java.util.List;

/**
 * The JSON of {@code docgen analyze}.
 *
 * <p>Provisional: the API returns only the narrative of the latest analysis ({@code
 * ArchitectureView}), so this shape belongs to the CLI. When the server can run analyses (phase B7)
 * and the full report enters {@code docs/api/openapi.yaml}, this view follows its schema and the
 * change is recorded in the CLI documentation. The field names already follow the API conventions
 * (camelCase, ISO 8601 timestamps, ids as strings).
 *
 * <p>Built field by field from the Core's records instead of serializing them, so a change inside
 * the Core or the engine contract cannot change what scripts read.
 */
public record AnalysisView(
    String id,
    String projectId,
    String operationId,
    String createdAt,
    String model,
    String promptVersion,
    Narrative narrative,
    Facts facts,
    List<String> analyzedFiles,
    int chunks,
    Context context) {

  /** What the model wrote. Untrusted text: it comes from a model that read the repository. */
  public record Narrative(
      String summary, String architecture, List<Component> components, List<String> observations) {}

  public record Component(String name, String description, List<String> paths) {}

  /** What the engine's analyzers found without the model. */
  public record Facts(
      List<Language> languages, List<Manifest> manifests, List<Technology> technologies) {}

  public record Language(String name, int files, int lines) {}

  public record Manifest(
      String path,
      String ecosystem,
      String name,
      String version,
      List<Dependency> dependencies,
      String error) {}

  public record Dependency(String name, String version, String scope) {}

  public record Technology(String name, List<String> evidence) {}

  /** What was sent to the engine and what was left out, and why (threat model T-03). */
  public record Context(
      List<IncludedFile> included,
      List<ExcludedPath> excluded,
      long bytes,
      boolean truncated,
      int redactions) {}

  public record IncludedFile(String path, long bytes, int redactions) {}

  public record ExcludedPath(String path, String reason) {}

  public static AnalysisView of(AnalysisReportInfo report) {
    EngineContract.CodeAnalysisResult result = report.result();
    return new AnalysisView(
        report.id().toString(),
        report.projectId().toString(),
        report.operationId().toString(),
        report.createdAt().toString(),
        report.model(),
        report.promptVersion(),
        narrative(result.narrative()),
        facts(result.facts()),
        nullToEmpty(result.analyzedFiles()),
        result.chunks(),
        context(report.context()));
  }

  private static Narrative narrative(EngineContract.AnalysisNarrative narrative) {
    return new Narrative(
        narrative.summary(),
        narrative.architecture(),
        nullToEmpty(narrative.components()).stream()
            .map(c -> new Component(c.name(), c.description(), nullToEmpty(c.paths())))
            .toList(),
        nullToEmpty(narrative.observations()));
  }

  private static Facts facts(EngineContract.ProjectFacts facts) {
    return new Facts(
        nullToEmpty(facts.languages()).stream()
            .map(l -> new Language(l.name(), l.files(), l.lines()))
            .toList(),
        nullToEmpty(facts.manifests()).stream()
            .map(m ->
                new Manifest(
                    m.path(),
                    m.ecosystem(),
                    m.name(),
                    m.version(),
                    nullToEmpty(m.dependencies()).stream()
                        .map(d -> new Dependency(d.name(), d.version(), d.scope()))
                        .toList(),
                    m.error()))
            .toList(),
        nullToEmpty(facts.technologies()).stream()
            .map(t -> new Technology(t.name(), nullToEmpty(t.evidence())))
            .toList());
  }

  private static Context context(ContextPackage.Report report) {
    return new Context(
        report.included().stream()
            .map(f -> new IncludedFile(f.path(), f.bytes(), f.redactions()))
            .toList(),
        report.excluded().stream().map(e -> new ExcludedPath(e.path(), e.reason().name())).toList(),
        report.bytes(),
        report.truncated(),
        report.redactions());
  }

  /** The engine may omit an empty list; the JSON always has one, so scripts need no null check. */
  private static <T> List<T> nullToEmpty(List<T> list) {
    return list == null ? List.of() : list;
  }
}
