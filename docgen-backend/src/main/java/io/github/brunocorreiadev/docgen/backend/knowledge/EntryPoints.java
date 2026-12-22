package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.EntryPoint;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.EntryPointKind;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Module;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Where a project starts: main functions, installed commands, containers and web pages.
 *
 * <p>Main functions are told by how a line begins, without parsing the language. It misses unusual
 * formatting, and it can mistake a line of a multi-line string; test sources, where such strings
 * live, are skipped.
 */
final class EntryPoints {

  static final int MAX_ENTRY_POINTS = 200;

  /** Most source read while looking for main functions. */
  static final long MAX_SOURCE_BYTES = 32L * 1024 * 1024;

  private static final Set<String> TEST_FOLDERS =
      Set.of("test", "tests", "testfixtures", "__tests__", "spec", "e2e");

  /** How the line of a main function begins, by extension. */
  private static final Map<String, List<String>> MAIN =
      Map.of(
          "java", List.of("public static void main(", "static void main("),
          "kt", List.of("fun main(", "suspend fun main("),
          "go", List.of("func main("),
          "rs", List.of("fn main("),
          "py", List.of("if __name__ == \"__main__\"", "if __name__ == '__main__'"));

  private EntryPoints() {}

  record Result(List<EntryPoint> entryPoints, boolean truncated) {}

  static Result find(
      Collection<InventoryEntry> files,
      List<Module> modules,
      Map<String, List<String>> commands,
      ModuleMapper.Contents contents) {
    // When a directory has two manifests, its files are shown under the first.
    Map<String, String> manifests = new TreeMap<>();
    for (Module module : modules) {
      manifests.putIfAbsent(
          module.directory().equals(".") ? "" : module.directory(), module.manifest());
    }
    List<EntryPoint> found = new ArrayList<>();
    commands.forEach((manifest, names) ->
        names.forEach(
            name -> found.add(new EntryPoint(EntryPointKind.COMMAND, name, manifest, manifest))));

    long read = 0;
    boolean truncated = false;
    for (InventoryEntry file : files) {
      String path = file.path();
      if (isTest(path)) {
        continue;
      }
      String directory = ModuleMapper.moduleDirectory(path, manifests.keySet());
      String module = directory == null ? null : manifests.get(directory);
      String name = RepositoryPaths.name(path);
      if (name.equals("Dockerfile") || name.startsWith("Dockerfile.")) {
        found.add(new EntryPoint(EntryPointKind.CONTAINER, name, path, module));
      } else if (name.equals("index.html") && isWebPage(path, directory, module)) {
        found.add(new EntryPoint(EntryPointKind.WEB_PAGE, name, path, module));
      } else if (name.equals("__main__.py")) {
        String folder = RepositoryPaths.name(RepositoryPaths.parent(path));
        found.add(
            new EntryPoint(EntryPointKind.MAIN, folder.isEmpty() ? name : folder, path, module));
      } else {
        List<String> starts = MAIN.get(extension(name));
        if (starts == null) {
          continue;
        }
        if (read + file.size() > MAX_SOURCE_BYTES) {
          truncated = true;
          continue;
        }
        read += file.size();
        String content = contents.read(path);
        if (content != null && hasMain(content, starts)) {
          found.add(
              new EntryPoint(
                  EntryPointKind.MAIN, name.substring(0, name.lastIndexOf('.')), path, module));
        }
      }
    }
    found.sort(Comparator.comparing(EntryPoint::path).thenComparing(EntryPoint::name));
    truncated |= found.size() > MAX_ENTRY_POINTS;
    return new Result(found.stream().limit(MAX_ENTRY_POINTS).toList(), truncated);
  }

  private static boolean hasMain(String content, List<String> starts) {
    return content
        .lines()
        .map(String::stripLeading)
        .anyMatch(line -> starts.stream().anyMatch(line::startsWith));
  }

  /** The page of an npm project, at its root or in the folders the usual tools serve. */
  private static boolean isWebPage(String path, String directory, String module) {
    if (module == null || !module.endsWith("package.json")) {
      return false;
    }
    String folder = RepositoryPaths.parent(path);
    return folder.equals(directory)
        || folder.equals(RepositoryPaths.join(directory, "public"))
        || folder.equals(RepositoryPaths.join(directory, "src"));
  }

  private static boolean isTest(String path) {
    for (String folder : RepositoryPaths.parent(path).toLowerCase(Locale.ROOT).split("/")) {
      if (TEST_FOLDERS.contains(folder)) {
        return true;
      }
    }
    return false;
  }

  private static String extension(String name) {
    int dot = name.lastIndexOf('.');
    return dot <= 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }
}
