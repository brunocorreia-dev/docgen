package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Dependency;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Module;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Technology;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Technologies told by declared dependencies and well-known files, each with the files that show
 * it. The names are those of the engine's analyzer ({@code docgen_ai/analyzers/technologies.py});
 * the two tables become one when the engine starts to receive these facts (D-46, phase B8).
 */
final class Technologies {

  static final int MAX_EVIDENCE = 10;

  /** By whole dependency name. */
  private static final Map<String, String> BY_NAME = new HashMap<>();

  /** By Maven group. */
  private static final Map<String, String> BY_GROUP =
      Map.ofEntries(
          Map.entry("org.springframework.boot", "Spring Boot"),
          Map.entry("org.springframework", "Spring Framework"),
          Map.entry("org.openjfx", "JavaFX"),
          Map.entry("org.junit.jupiter", "JUnit 5"),
          Map.entry("org.hibernate.orm", "Hibernate"),
          Map.entry("org.flywaydb", "Flyway"),
          Map.entry("io.quarkus", "Quarkus"),
          Map.entry("io.micronaut", "Micronaut"),
          Map.entry("info.picocli", "Picocli"));

  private static final Map<String, String> BY_FILE = new HashMap<>();

  static {
    BY_NAME.put("junit:junit", "JUnit 4");
    BY_NAME.put("com.h2database:h2", "H2 Database");
    BY_NAME.put("org.postgresql:postgresql", "PostgreSQL");
    BY_NAME.put("com.mysql:mysql-connector-j", "MySQL");
    BY_NAME.put("react", "React");
    BY_NAME.put("react-dom", "React");
    BY_NAME.put("next", "Next.js");
    BY_NAME.put("vue", "Vue.js");
    BY_NAME.put("nuxt", "Nuxt");
    BY_NAME.put("@angular/core", "Angular");
    BY_NAME.put("svelte", "Svelte");
    BY_NAME.put("express", "Express");
    BY_NAME.put("@nestjs/core", "NestJS");
    BY_NAME.put("typescript", "TypeScript");
    BY_NAME.put("vite", "Vite");
    BY_NAME.put("webpack", "webpack");
    BY_NAME.put("jest", "Jest");
    BY_NAME.put("vitest", "Vitest");
    BY_NAME.put("electron", "Electron");
    BY_NAME.put("fastapi", "FastAPI");
    BY_NAME.put("django", "Django");
    BY_NAME.put("flask", "Flask");
    BY_NAME.put("pydantic", "Pydantic");
    BY_NAME.put("sqlalchemy", "SQLAlchemy");
    BY_NAME.put("pytest", "pytest");
    BY_NAME.put("numpy", "NumPy");
    BY_NAME.put("pandas", "pandas");
    BY_NAME.put("scikit-learn", "scikit-learn");
    BY_NAME.put("torch", "PyTorch");
    BY_NAME.put("tensorflow", "TensorFlow");
    BY_NAME.put("uvicorn", "Uvicorn");

    BY_FILE.put("Dockerfile", "Docker");
    BY_FILE.put("docker-compose.yml", "Docker Compose");
    BY_FILE.put("docker-compose.yaml", "Docker Compose");
    BY_FILE.put("compose.yml", "Docker Compose");
    BY_FILE.put("compose.yaml", "Docker Compose");
    BY_FILE.put("go.mod", "Go modules");
    BY_FILE.put("Cargo.toml", "Cargo");
    BY_FILE.put("tsconfig.json", "TypeScript");
    BY_FILE.put("uv.lock", "uv");
    BY_FILE.put("poetry.lock", "Poetry");
    BY_FILE.put("mvnw", "Maven Wrapper");
    BY_FILE.put("gradlew", "Gradle Wrapper");
    BY_FILE.put("Makefile", "Make");
  }

  private static final Map<Ecosystem, String> BY_ECOSYSTEM =
      Map.of(
          Ecosystem.MAVEN, "Maven",
          Ecosystem.GRADLE, "Gradle",
          Ecosystem.NPM, "npm",
          Ecosystem.PYTHON, "Python packaging");

  private Technologies() {}

  static List<Technology> of(Collection<String> files, List<Module> modules) {
    Map<String, Set<String>> evidence = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for (Module module : modules) {
      add(evidence, BY_ECOSYSTEM.get(module.ecosystem()), module.manifest());
      for (Dependency dependency : module.dependencies()) {
        add(evidence, ofDependency(module.ecosystem(), dependency.name()), module.manifest());
      }
    }
    for (String file : files) {
      String name = RepositoryPaths.name(file);
      add(evidence, name.startsWith("Dockerfile.") ? "Docker" : BY_FILE.get(name), file);
      if (RepositoryPaths.parent(file).endsWith(".github/workflows")
          && (name.endsWith(".yml") || name.endsWith(".yaml"))) {
        add(evidence, "GitHub Actions", file);
      }
    }
    return evidence.entrySet().stream()
        .map(e -> new Technology(e.getKey(), List.copyOf(e.getValue())))
        .toList();
  }

  private static String ofDependency(Ecosystem ecosystem, String name) {
    String key =
        ecosystem == Ecosystem.PYTHON
            ? PythonManifest.normalize(name)
            : name.toLowerCase(Locale.ROOT);
    int colon = key.indexOf(':');
    String byGroup = colon > 0 ? BY_GROUP.get(key.substring(0, colon)) : null;
    return byGroup != null ? byGroup : BY_NAME.get(key);
  }

  private static void add(Map<String, Set<String>> evidence, String technology, String file) {
    if (technology == null) {
      return;
    }
    Set<String> files = evidence.computeIfAbsent(technology, t -> new TreeSet<>());
    if (files.size() < MAX_EVIDENCE) {
      files.add(file);
    }
  }
}
