package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ArchitectureView;
import io.github.brunocorreiadev.docgen.api.model.ArchitectureView.ModuleView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.cli.output.Markdown;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** The architecture map as a document, for {@code docgen architecture --export <file>.md}. */
final class ArchitectureMarkdown {

  private ArchitectureMarkdown() {}

  static Markdown of(ProjectView project, ArchitectureView map) {
    Markdown document =
        new Markdown()
            .heading(1, "Architecture of " + project.name())
            .paragraph(
                Formats.count(map.files(), "file")
                    + ", "
                    + Formats.bytes(map.bytes())
                    + ". Map of "
                    + TaskFormats.time(map.generatedAt())
                    + ", made by DocGen from the manifests and the names of the files.");
    if (map.stale()) {
      document.paragraph("The repository was not available: this is the last map made of it.");
    }
    if (map.truncated()) {
      document.paragraph("A limit left part of the repository out of the map.");
    }
    modules(document, map.modules());
    table(
        document,
        "Languages",
        List.of("Language", "Files", "Size"),
        map.languages().stream()
            .map(l -> List.of(l.name(), Integer.toString(l.files()), Formats.bytes(l.bytes())))
            .toList());
    table(
        document,
        "Technologies",
        List.of("Technology", "Seen in"),
        map.technologies().stream()
            .map(t -> List.of(t.name(), String.join(", ", t.evidence())))
            .toList());
    table(
        document,
        "Entry points",
        List.of("Kind", "Name", "Path"),
        map.entryPoints().stream().map(e -> List.of(e.kind(), e.name(), e.path())).toList());
    table(
        document,
        "Documentation",
        List.of("Kind", "Path", "Title"),
        map.documentation().stream()
            .map(d -> List.of(d.kind(), d.path(), known(d.title())))
            .toList());
    analysis(document, map.analysis());
    return document;
  }

  private static void modules(Markdown document, List<ModuleView> modules) {
    if (modules.isEmpty()) {
      document
          .heading(2, "Modules")
          .paragraph("No build manifest found (Maven, Gradle, npm or Python).");
      return;
    }
    Map<String, String> names =
        modules.stream().collect(Collectors.toMap(ModuleView::manifest, ModuleView::name));
    table(
        document,
        "Modules",
        List.of("Module", "Manifest", "Version", "Files", "External dependencies", "Depends on"),
        modules.stream()
            .map(m ->
                List.of(
                    m.name(),
                    m.manifest(),
                    known(m.version()),
                    Integer.toString(m.files()),
                    m.externalDependencies() + (m.partial() ? " or more" : ""),
                    m.internalDependencies().stream()
                        .map(target -> names.getOrDefault(target, target))
                        .collect(Collectors.joining(", "))))
            .toList());
  }

  /** What a model wrote is marked as such: the rest of the document is not an opinion. */
  private static void analysis(Markdown document, ArchitectureView.AnalysisSummaryView analysis) {
    if (analysis == null) {
      return;
    }
    document
        .heading(2, "Analysis")
        .paragraph(
            "Written by the model "
                + analysis.model()
                + " at "
                + TaskFormats.time(analysis.createdAt())
                + ". A model makes mistakes: check what it says.");
    quote(document, analysis.summary());
    quote(document, analysis.architecture());
    if (!analysis.components().isEmpty()) {
      document.table(
          List.of("Component", "What it does", "Paths"),
          analysis.components().stream()
              .map(c -> List.of(c.name(), known(c.description()), String.join(", ", c.paths())))
              .toList());
    }
    if (!analysis.observations().isEmpty()) {
      document.heading(3, "Observations").bullets(analysis.observations());
    }
  }

  private static void quote(Markdown document, String text) {
    if (text != null && !text.isBlank()) {
      document.quote(text);
    }
  }

  private static void table(
      Markdown document, String title, List<String> headers, List<List<String>> rows) {
    if (!rows.isEmpty()) {
      document.heading(2, title).table(headers, rows);
    }
  }

  private static String known(String value) {
    return Objects.requireNonNullElse(value, "-");
  }
}
