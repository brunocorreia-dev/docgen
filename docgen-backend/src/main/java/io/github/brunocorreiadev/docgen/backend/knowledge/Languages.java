package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Language;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Languages by file extension or well-known name. The same names as the engine's analyzer ({@code
 * docgen_ai/analyzers/languages.py}), so {@code analyze} and {@code architecture} agree (D-46).
 */
final class Languages {

  private static final Map<String, String> EXTENSIONS =
      Map.ofEntries(
          Map.entry("java", "Java"),
          Map.entry("kt", "Kotlin"),
          Map.entry("kts", "Kotlin"),
          Map.entry("scala", "Scala"),
          Map.entry("groovy", "Groovy"),
          Map.entry("gradle", "Groovy"),
          Map.entry("py", "Python"),
          Map.entry("pyi", "Python"),
          Map.entry("js", "JavaScript"),
          Map.entry("mjs", "JavaScript"),
          Map.entry("cjs", "JavaScript"),
          Map.entry("jsx", "JavaScript"),
          Map.entry("ts", "TypeScript"),
          Map.entry("tsx", "TypeScript"),
          Map.entry("go", "Go"),
          Map.entry("rs", "Rust"),
          Map.entry("c", "C"),
          Map.entry("h", "C"),
          Map.entry("cc", "C++"),
          Map.entry("cpp", "C++"),
          Map.entry("cxx", "C++"),
          Map.entry("hpp", "C++"),
          Map.entry("cs", "C#"),
          Map.entry("rb", "Ruby"),
          Map.entry("php", "PHP"),
          Map.entry("swift", "Swift"),
          Map.entry("dart", "Dart"),
          Map.entry("sql", "SQL"),
          Map.entry("sh", "Shell"),
          Map.entry("bash", "Shell"),
          Map.entry("ps1", "PowerShell"),
          Map.entry("html", "HTML"),
          Map.entry("htm", "HTML"),
          Map.entry("css", "CSS"),
          Map.entry("scss", "SCSS"),
          Map.entry("vue", "Vue"),
          Map.entry("svelte", "Svelte"),
          Map.entry("xml", "XML"),
          Map.entry("yml", "YAML"),
          Map.entry("yaml", "YAML"),
          Map.entry("json", "JSON"),
          Map.entry("toml", "TOML"),
          Map.entry("md", "Markdown"),
          Map.entry("properties", "Properties"));

  private static final Map<String, String> FILE_NAMES =
      Map.of("Dockerfile", "Dockerfile", "Makefile", "Makefile", "CMakeLists.txt", "CMake");

  private Languages() {}

  /** Most files first; ties by name, so the order is the same from one run to the next. */
  static List<Language> of(Collection<InventoryEntry> files) {
    Map<String, long[]> totals = new HashMap<>();
    for (InventoryEntry file : files) {
      String language = of(file.path());
      if (language != null) {
        long[] total = totals.computeIfAbsent(language, l -> new long[2]);
        total[0]++;
        total[1] += file.size();
      }
    }
    return totals.entrySet().stream()
        .map(e -> new Language(e.getKey(), (int) e.getValue()[0], e.getValue()[1]))
        .sorted(Comparator.comparingInt(Language::files).reversed().thenComparing(Language::name))
        .toList();
  }

  /** The language of one file, or null. */
  static String of(String path) {
    String name = RepositoryPaths.name(path);
    String known = FILE_NAMES.get(name);
    if (known != null) {
      return known;
    }
    int dot = name.lastIndexOf('.');
    return dot <= 0 ? null : EXTENSIONS.get(name.substring(dot + 1).toLowerCase(Locale.ROOT));
  }
}
