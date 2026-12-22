package io.github.brunocorreiadev.docgen.backend.knowledge;

import static io.github.brunocorreiadev.docgen.backend.knowledge.RepositoryPaths.join;
import static io.github.brunocorreiadev.docgen.backend.knowledge.RepositoryPaths.matches;
import static io.github.brunocorreiadev.docgen.backend.knowledge.RepositoryPaths.name;
import static io.github.brunocorreiadev.docgen.backend.knowledge.RepositoryPaths.parent;
import static io.github.brunocorreiadev.docgen.backend.knowledge.RepositoryPaths.resolve;

import io.github.brunocorreiadev.docgen.backend.knowledge.Manifest.Declared;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Dependency;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Module;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Puts the manifests of a repository together: which modules there are, which one declares which,
 * and which dependencies point at another module of the same repository (D-46).
 */
final class ModuleMapper {

  /** Most modules kept; more are reported as a truncated map. */
  static final int MAX_MODULES = 500;

  /** Most dependencies, children or commands kept from one manifest. */
  static final int MAX_ENTRIES = 500;

  /** Most dependencies kept in one map, which is stored and sent as a whole. */
  static final int MAX_DEPENDENCIES = 20_000;

  /** Most workspace globs tried in one repository, and most exclusions in one manifest. */
  private static final int MAX_GLOBS = 1_000;

  private static final int MAX_EXCLUSIONS = 50;

  /** Reads a file of the inventory; null when it cannot be read as text. */
  interface Contents {
    String read(String path);
  }

  /**
   * @param commands commands per module, by manifest path
   */
  record Result(List<Module> modules, Map<String, List<String>> commands, boolean truncated) {}

  private final Set<String> files;
  private final Contents contents;
  private boolean truncated;

  /** A module before its links to the others are known. */
  private static final class Draft {
    final String path;
    final Ecosystem ecosystem;
    Manifest manifest;
    String error;
    String name;
    String parent;

    /** Gradle only: the directory of the settings file that includes this project. */
    String gradleRoot;

    Draft(String path, Ecosystem ecosystem) {
      this.path = path;
      this.ecosystem = ecosystem;
    }

    String directory() {
      return RepositoryPaths.parent(path);
    }
  }

  private ModuleMapper(Collection<String> files, Contents contents) {
    this.files = new TreeSet<>(files);
    this.contents = contents;
  }

  static Result map(Collection<String> files, Contents contents) {
    return new ModuleMapper(files, contents).map();
  }

  private Result map() {
    Map<String, Draft> drafts = new TreeMap<>();
    // Files that describe the same directory make one module, whichever of them it is named after.
    Map<String, List<String>> gradle = new TreeMap<>();
    Map<String, List<String>> python = new TreeMap<>();
    for (String path : files) {
      switch (name(path)) {
        case "pom.xml" -> add(drafts, readMaven(path));
        case "package.json" -> add(drafts, readNpm(path));
        case "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts" ->
            gradle.computeIfAbsent(parent(path), d -> new ArrayList<>()).add(name(path));
        default -> {
          if (isPython(name(path))) {
            python.computeIfAbsent(parent(path), d -> new ArrayList<>()).add(name(path));
          }
        }
      }
    }
    python.forEach((directory, names) -> add(drafts, readPython(directory, names)));
    gradle.forEach((directory, names) -> add(drafts, readGradle(directory, names)));

    nameModules(drafts);
    linkParents(drafts);
    return new Result(modules(drafts), commands(drafts), truncated);
  }

  private static boolean isPython(String name) {
    return name.equals("pyproject.toml") || name.equals("setup.py") || isRequirements(name);
  }

  /** {@code requirements.txt}, or with a suffix such as {@code requirements-dev.txt}. */
  private static boolean isRequirements(String name) {
    if (!name.startsWith("requirements") || !name.endsWith(".txt")) {
      return false;
    }
    String stem = name.substring("requirements".length(), name.length() - ".txt".length());
    return stem.isEmpty()
        || (stem.length() > 1
            && (stem.charAt(0) == '-' || stem.charAt(0) == '.' || stem.charAt(0) == '_'));
  }

  private void add(Map<String, Draft> drafts, Draft draft) {
    if (draft == null) {
      return;
    }
    if (drafts.size() >= MAX_MODULES) {
      truncated = true;
      return;
    }
    drafts.put(draft.path, draft);
  }

  // ---------- One module at a time ----------

  private interface Parser {
    Manifest parse(String content) throws ManifestException;
  }

  private Draft read(String path, Ecosystem ecosystem, Parser parser) {
    Draft draft = new Draft(path, ecosystem);
    String content = contents.read(path);
    if (content == null) {
      draft.error = "not readable: too large, or not UTF-8 text";
      draft.manifest = Manifest.empty(true);
      return draft;
    }
    try {
      draft.manifest = parser.parse(content);
    } catch (ManifestException e) {
      // The module exists even when its manifest is broken: the map says so and goes on.
      draft.error = e.getMessage();
      draft.manifest = Manifest.empty(true);
    }
    draft.manifest = limited(draft.manifest);
    return draft;
  }

  private Draft readMaven(String path) {
    return read(path, Ecosystem.MAVEN, MavenManifest::read);
  }

  private Draft readNpm(String path) {
    boolean pnpm = files.contains(join(parent(path), "pnpm-workspace.yaml"));
    return read(path, Ecosystem.NPM, content -> NpmManifest.read(content, pnpm));
  }

  /**
   * One module per directory. Many repositories keep only tool settings in {@code pyproject.toml}
   * and the dependencies in {@code requirements.txt}, so both are read and joined.
   */
  private Draft readPython(String directory, List<String> names) {
    List<String> requirements =
        names.stream()
            .filter(ModuleMapper::isRequirements)
            .sorted((a, b) -> a.length() != b.length() ? a.length() - b.length() : a.compareTo(b))
            .toList();
    String main =
        names.contains("pyproject.toml")
            ? "pyproject.toml"
            : names.contains("setup.py") ? "setup.py" : requirements.getFirst();
    // setup.py is a program: that the module exists is all it says without being run.
    Draft draft =
        read(
            join(directory, main),
            Ecosystem.PYTHON,
            content ->
                main.equals("pyproject.toml")
                    ? PythonManifest.readPyproject(content)
                    : Manifest.empty(main.equals("setup.py")));
    for (String name : requirements) {
      String content = contents.read(join(directory, name));
      draft.manifest =
          content == null
              ? merge(draft.manifest, Manifest.empty(true))
              : merge(
                  draft.manifest,
                  PythonManifest.readRequirements(content, PythonManifest.requirementsScope(name)));
    }
    return draft;
  }

  /** The first manifest, with the dependencies of the second that it does not have yet. */
  private Manifest merge(Manifest first, Manifest second) {
    Map<String, Declared> dependencies = new LinkedHashMap<>();
    for (List<Declared> source : List.of(first.dependencies(), second.dependencies())) {
      for (Declared dependency : source) {
        dependencies.putIfAbsent(PythonManifest.normalize(dependency.name()), dependency);
      }
    }
    return limited(
        new Manifest(
            first.name(),
            first.version(),
            List.copyOf(dependencies.values()),
            first.children(),
            first.parentPath(),
            first.commands(),
            first.partial() || second.partial()));
  }

  /** At most {@link #MAX_ENTRIES} of everything a manifest lists; the map says when it cut. */
  private Manifest limited(Manifest manifest) {
    return new Manifest(
        manifest.name(),
        manifest.version(),
        limited(manifest.dependencies()),
        limited(manifest.children()),
        manifest.parentPath(),
        limited(manifest.commands()),
        manifest.partial());
  }

  private <T> List<T> limited(List<T> entries) {
    if (entries.size() <= MAX_ENTRIES) {
      return entries;
    }
    truncated = true;
    return List.copyOf(entries.subList(0, MAX_ENTRIES));
  }

  private Draft readGradle(String directory, List<String> names) {
    String build = first(names, "build.gradle.kts", "build.gradle");
    String settings = first(names, "settings.gradle.kts", "settings.gradle");
    Draft draft =
        read(
            join(directory, build != null ? build : settings),
            Ecosystem.GRADLE,
            content ->
                build != null
                    ? GradleManifest.readBuild(content)
                    : GradleManifest.readSettings(content));
    if (settings != null) {
      draft.gradleRoot = directory;
    }
    if (build != null && settings != null) {
      String content = contents.read(join(directory, settings));
      if (content != null) {
        Manifest declared = GradleManifest.readSettings(content);
        Manifest own = draft.manifest;
        draft.manifest =
            new Manifest(
                declared.name(),
                own.version(),
                own.dependencies(),
                declared.children(),
                null,
                List.of(),
                true);
      }
    }
    return draft;
  }

  private static String first(List<String> names, String... candidates) {
    for (String candidate : candidates) {
      if (names.contains(candidate)) {
        return candidate;
      }
    }
    return null;
  }

  // ---------- The modules together ----------

  private static void nameModules(Map<String, Draft> drafts) {
    // The deepest settings file above a Gradle project is the one that includes it.
    Set<String> gradleRoots = new TreeSet<>();
    drafts.values().stream()
        .filter(d -> d.gradleRoot != null)
        .forEach(d -> gradleRoots.add(d.gradleRoot));
    for (Draft draft : drafts.values()) {
      draft.name = draft.manifest.name();
      if (draft.ecosystem == Ecosystem.GRADLE && draft.gradleRoot == null) {
        String root = draft.directory();
        while (!gradleRoots.contains(root) && !root.isEmpty()) {
          root = parent(root);
        }
        if (gradleRoots.contains(root)) {
          draft.gradleRoot = root;
          draft.name = projectPath(root, draft.directory());
        }
      }
      if (draft.name == null) {
        // At the repository's root the directory's name is the user's choice, not the project's.
        draft.name = draft.directory().isEmpty() ? name(draft.path) : name(draft.directory());
      }
    }
  }

  /** {@code :services:api} for {@code services/api} under a Gradle root. */
  private static String projectPath(String root, String directory) {
    String relative = root.isEmpty() ? directory : directory.substring(root.length() + 1);
    return ":" + relative.replace('/', ':');
  }

  private void linkParents(Map<String, Draft> drafts) {
    int globs = 0;
    for (Draft owner : drafts.values()) {
      List<String> excluded = exclusions(owner);
      for (String child : owner.manifest.children()) {
        // Every glob is tried against every module, so a repository cannot ask for too many.
        if (child.contains("*") && ++globs > MAX_GLOBS) {
          truncated = true;
          continue;
        }
        for (Draft candidate : declared(owner, child, excluded, drafts)) {
          adopt(owner, candidate, drafts);
        }
      }
    }
    // Maven's <parent> is inheritance, not containment: it only counts when no module lists the
    // child. The path must lead to the artifact it names, or Maven would look in a repository.
    for (Draft child : drafts.values()) {
      if (child.manifest.parentPath() == null) {
        continue;
      }
      String path = resolve(child.directory(), child.manifest.parentPath());
      Draft owner = path == null ? null : drafts.get(path);
      if (owner != null
          && child.manifest.dependencies().stream()
              .anyMatch(d -> d.scope().equals("parent") && d.name().equals(owner.name))) {
        adopt(owner, child, drafts);
      }
    }
  }

  /** Entries such as {@code !packages/old}, which take away from what the others add. */
  private static List<String> exclusions(Draft owner) {
    return owner.manifest.children().stream()
        .filter(child -> child.startsWith("!"))
        .limit(MAX_EXCLUSIONS)
        .map(child -> resolve(owner.directory(), child.substring(1)))
        .filter(Objects::nonNull)
        .toList();
  }

  /** The modules a manifest means by one entry of its list of children. */
  private static List<Draft> declared(
      Draft owner, String child, List<String> excluded, Map<String, Draft> drafts) {
    String path = child.startsWith("!") ? null : resolve(owner.directory(), child);
    if (path == null) {
      return List.of();
    }
    if (owner.ecosystem == Ecosystem.MAVEN) {
      Draft module = drafts.get(path.endsWith(".xml") ? path : join(path, "pom.xml"));
      return module == null ? List.of() : List.of(module);
    }
    return drafts.values().stream()
        .filter(d -> d.ecosystem == owner.ecosystem && matches(path, d.directory()))
        .filter(d -> excluded.stream().noneMatch(glob -> matches(glob, d.directory())))
        .toList();
  }

  /** The first module to declare a child keeps it, and a circle of declarations is not followed. */
  private static void adopt(Draft owner, Draft child, Map<String, Draft> drafts) {
    if (child.parent != null) {
      return;
    }
    for (Draft above = owner; above != null; ) {
      if (above == child) {
        return;
      }
      above = above.parent == null ? null : drafts.get(above.parent);
    }
    child.parent = owner.path;
  }

  private List<Module> modules(Map<String, Draft> drafts) {
    Map<String, String> byName = new HashMap<>();
    for (Draft draft : drafts.values()) {
      byName.putIfAbsent(key(draft, draft.name), draft.path);
    }
    Map<String, Integer> fileCounts = countFiles(drafts);
    int kept = 0;
    List<Module> modules = new ArrayList<>();
    for (Draft draft : drafts.values()) {
      List<Dependency> dependencies = new ArrayList<>();
      for (Declared declared : draft.manifest.dependencies()) {
        if (kept >= MAX_DEPENDENCIES) {
          truncated = true;
          break;
        }
        String target = byName.get(key(draft, declared.name()));
        if (draft.path.equals(target)) {
          target = null;
        }
        if (declared.scope().equals("parent") && target != null) {
          continue; // Already said by the module's parent.
        }
        dependencies.add(
            new Dependency(
                clean(declared.name()),
                clean(declared.version()),
                clean(declared.scope()),
                target));
        kept++;
      }
      modules.add(
          new Module(
              draft.path,
              draft.directory().isEmpty() ? "." : draft.directory(),
              draft.ecosystem,
              clean(draft.name),
              clean(draft.manifest.version()),
              draft.parent,
              fileCounts.getOrDefault(draft.directory(), 0),
              dependencies,
              draft.manifest.partial(),
              draft.error));
    }
    return modules;
  }

  /** What a name means inside its build system: a Gradle path only means something in its build. */
  private static String key(Draft draft, String name) {
    return switch (draft.ecosystem) {
      case PYTHON -> "PYTHON " + PythonManifest.normalize(name);
      case GRADLE -> "GRADLE " + draft.gradleRoot + " " + name;
      default -> draft.ecosystem + " " + name;
    };
  }

  /** Files per module directory, each counted for the deepest one that holds it. */
  private Map<String, Integer> countFiles(Map<String, Draft> drafts) {
    Set<String> directories = new TreeSet<>();
    drafts.values().forEach(d -> directories.add(d.directory()));
    Map<String, Integer> counts = new HashMap<>();
    for (String file : files) {
      String directory = moduleDirectory(file, directories);
      if (directory != null) {
        counts.merge(directory, 1, Integer::sum);
      }
    }
    return counts;
  }

  /** The deepest of {@code directories} that holds the file, or null. */
  static String moduleDirectory(String file, Set<String> directories) {
    String directory = parent(file);
    while (!directories.contains(directory)) {
      if (directory.isEmpty()) {
        return null;
      }
      directory = parent(directory);
    }
    return directory;
  }

  private static Map<String, List<String>> commands(Map<String, Draft> drafts) {
    Map<String, List<String>> commands = new TreeMap<>();
    for (Draft draft : drafts.values()) {
      if (!draft.manifest.commands().isEmpty()) {
        commands.put(
            draft.path, draft.manifest.commands().stream().map(ModuleMapper::clean).toList());
      }
    }
    return commands;
  }

  /** Longest name, version or title kept from a file. */
  static final int MAX_TEXT = 200;

  /**
   * Text of the repository as one short line: control and invisible characters become spaces, so a
   * name cannot forge a line of a report or reorder what the user reads.
   */
  static String clean(String text) {
    if (text == null) {
      return null;
    }
    StringBuilder out = new StringBuilder();
    text.codePoints()
        .limit(MAX_TEXT)
        .forEach(c -> {
          int type = Character.getType(c);
          boolean hidden =
              type == Character.CONTROL
                  || type == Character.FORMAT
                  || type == Character.LINE_SEPARATOR
                  || type == Character.PARAGRAPH_SEPARATOR
                  || type == Character.SURROGATE;
          out.appendCodePoint(hidden ? ' ' : c);
        });
    return out.toString().strip();
  }
}
