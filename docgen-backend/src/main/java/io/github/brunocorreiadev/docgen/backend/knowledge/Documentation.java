package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Document;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.DocumentKind;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Finds the documentation of a repository by file name and place, in English or Portuguese. */
final class Documentation {

  static final int MAX_DOCUMENTS = 300;

  private static final Set<String> TEXT = Set.of("md", "markdown", "adoc", "rst", "txt", "");
  private static final Set<String> MARKUP = Set.of("md", "markdown", "adoc", "rst");
  private static final Set<String> SPECIFICATION = Set.of("yaml", "yml", "json");
  private static final Set<String> FOLDERS = Set.of("docs", "doc", "documentation", "documentacao");
  private static final Set<String> DECISIONS = Set.of("adr", "adrs", "decisions", "decisoes");
  private static final Set<String> ARCHITECTURE = Set.of("architecture", "arquitetura");

  private Documentation() {}

  record Result(List<Document> documents, boolean truncated) {}

  static Result find(Collection<String> files, ModuleMapper.Contents contents) {
    List<Document> found = new ArrayList<>();
    for (String file : files) {
      DocumentKind kind = kindOf(file);
      if (kind != null) {
        found.add(new Document(kind, file, null));
      }
    }
    found.sort(Comparator.comparing(Document::kind).thenComparing(Document::path));
    boolean truncated = found.size() > MAX_DOCUMENTS;
    // Titles are read only for the documents that are kept.
    return new Result(
        found.stream()
            .limit(MAX_DOCUMENTS)
            .map(d -> new Document(d.kind(), d.path(), title(d.path(), contents)))
            .toList(),
        truncated);
  }

  /** What the file documents, or null for a file that is not documentation. */
  static DocumentKind kindOf(String path) {
    String name = RepositoryPaths.name(path).toLowerCase(Locale.ROOT);
    int dot = name.lastIndexOf('.');
    String stem = dot <= 0 ? name : name.substring(0, dot);
    String extension = dot <= 0 ? "" : name.substring(dot + 1);
    if (SPECIFICATION.contains(extension)) {
      boolean contract =
          stem.startsWith("openapi") || stem.startsWith("swagger") || stem.startsWith("asyncapi");
      return contract ? DocumentKind.API_CONTRACT : null;
    }
    if (!TEXT.contains(extension)) {
      return null;
    }
    if (stem.equals("readme") || stem.startsWith("readme.") || stem.startsWith("readme-")) {
      return DocumentKind.README;
    }
    switch (stem) {
      case "changelog", "changes", "history" -> {
        return DocumentKind.CHANGELOG;
      }
      case "contributing" -> {
        return DocumentKind.CONTRIBUTING;
      }
      case "security" -> {
        return DocumentKind.SECURITY;
      }
      case "license", "licence", "notice", "copying" -> {
        return DocumentKind.LICENSE;
      }
      default -> {
        // Told by the folder, below.
      }
    }
    if (!MARKUP.contains(extension)) {
      return null;
    }
    List<String> folders =
        List.of(RepositoryPaths.parent(path).toLowerCase(Locale.ROOT).split("/"));
    if (folders.stream().anyMatch(DECISIONS::contains)) {
      return DocumentKind.DECISION;
    }
    if (folders.stream().anyMatch(ARCHITECTURE::contains)
        || ARCHITECTURE.stream().anyMatch(stem::contains)) {
      return DocumentKind.ARCHITECTURE;
    }
    boolean guide = path.indexOf('/') < 0 || folders.stream().anyMatch(FOLDERS::contains);
    return guide ? DocumentKind.GUIDE : null;
  }

  private static String title(String path, ModuleMapper.Contents contents) {
    String name = path.toLowerCase(Locale.ROOT);
    String marker =
        name.endsWith(".adoc")
            ? "= "
            : name.endsWith(".md") || name.endsWith(".markdown") ? "# " : null;
    String content = marker == null ? null : contents.read(path);
    if (content == null) {
      return null;
    }
    return content
        .lines()
        .filter(line -> line.startsWith(marker))
        .map(line -> ModuleMapper.clean(line.substring(marker.length())))
        .filter(title -> !title.isEmpty())
        .findFirst()
        .orElse(null);
  }
}
