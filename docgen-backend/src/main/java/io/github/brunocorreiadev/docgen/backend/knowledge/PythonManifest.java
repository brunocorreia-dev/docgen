package io.github.brunocorreiadev.docgen.backend.knowledge;

import static io.github.brunocorreiadev.docgen.backend.knowledge.NpmManifest.string;
import static io.github.brunocorreiadev.docgen.backend.knowledge.NpmManifest.strings;

import io.github.brunocorreiadev.docgen.backend.knowledge.Manifest.Declared;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.toml.TomlMapper;

/** Reads {@code pyproject.toml} (PEP 621, PEP 735, Poetry, uv) and {@code requirements*.txt}. */
final class PythonManifest {

  private static final TomlMapper TOML = TomlMapper.builder().build();

  private PythonManifest() {}

  static Manifest readPyproject(String content) throws ManifestException {
    JsonNode root;
    try {
      root = TOML.readTree(content);
    } catch (JacksonException e) {
      throw new ManifestException("not valid TOML" + NpmManifest.line(e));
    }
    JsonNode project = root.path("project");
    JsonNode poetry = root.path("tool").path("poetry");

    List<Declared> dependencies = new ArrayList<>();
    addAll(dependencies, project.get("dependencies"), "runtime");
    project
        .path("optional-dependencies")
        .properties()
        .forEach(extra -> addAll(dependencies, extra.getValue(), "extra:" + extra.getKey()));
    // Entries that include another group are tables, not requirements, and are skipped.
    root.path("dependency-groups")
        .properties()
        .forEach(group -> addAll(dependencies, group.getValue(), "group:" + group.getKey()));
    addPoetry(dependencies, poetry.path("dependencies"), "runtime");
    poetry
        .path("group")
        .properties()
        .forEach(group ->
            addPoetry(
                dependencies, group.getValue().path("dependencies"), "group:" + group.getKey()));

    List<String> commands = new ArrayList<>();
    for (JsonNode scripts :
        List.of(project.path("scripts"), project.path("gui-scripts"), poetry.path("scripts"))) {
      scripts.properties().forEach(script -> commands.add(script.getKey()));
    }
    String name = string(project.get("name"));
    String version = string(project.get("version"));
    return new Manifest(
        name != null ? name : string(poetry.get("name")),
        version != null ? version : string(poetry.get("version")),
        dependencies,
        strings(root.path("tool").path("uv").path("workspace").get("members")),
        null,
        commands,
        strings(project.get("dynamic")).contains("dependencies"));
  }

  static Manifest readRequirements(String content, String scope) {
    List<Declared> dependencies = new ArrayList<>();
    // Lines that include another file, set an option or point at a URL name nothing by themselves.
    boolean partial = false;
    for (String raw : content.split("\\R")) {
      int comment = raw.indexOf(" #");
      String line = (comment < 0 ? raw : raw.substring(0, comment)).strip();
      if (line.isEmpty() || line.startsWith("#")) {
        continue;
      }
      Declared dependency = requirement(line, scope);
      if (dependency == null || line.contains("://")) {
        partial = true;
      } else {
        dependencies.add(dependency);
      }
    }
    return new Manifest(null, null, dependencies, List.of(), null, List.of(), partial);
  }

  /** {@code requirements-dev.txt} is scope {@code dev}; plain {@code requirements.txt}, runtime. */
  static String requirementsScope(String fileName) {
    String stem = fileName.substring("requirements".length(), fileName.length() - ".txt".length());
    return stem.isEmpty() ? "runtime" : stem.substring(1).toLowerCase(Locale.ROOT);
  }

  /** The name without case and with every separator as one dash (PEP 503). */
  static String normalize(String name) {
    StringBuilder out = new StringBuilder(name.length());
    for (char c : name.toLowerCase(Locale.ROOT).toCharArray()) {
      boolean separator = c == '-' || c == '_' || c == '.';
      if (!separator) {
        out.append(c);
      } else if (out.isEmpty() || out.charAt(out.length() - 1) != '-') {
        out.append('-');
      }
    }
    return out.toString();
  }

  private static void addAll(List<Declared> dependencies, JsonNode requirements, String scope) {
    for (String requirement : strings(requirements)) {
      Declared dependency = requirement(requirement, scope);
      if (dependency != null) {
        dependencies.add(dependency);
      }
    }
  }

  private static void addPoetry(List<Declared> dependencies, JsonNode table, String scope) {
    table
        .properties()
        .forEach(entry -> {
          if (!entry.getKey().equalsIgnoreCase("python")) {
            JsonNode spec = entry.getValue();
            String version = spec.isObject() ? string(spec.get("version")) : string(spec);
            dependencies.add(new Declared(entry.getKey(), version, scope));
          }
        });
  }

  /** {@code name[extras] specifier ; marker} (PEP 508), or null when it does not start so. */
  static Declared requirement(String text, String scope) {
    String line = text.strip();
    int end = 0;
    while (end < line.length() && isNameChar(line.charAt(end), end == 0)) {
      end++;
    }
    if (end == 0) {
      return null;
    }
    String name = line.substring(0, end);
    String rest = line.substring(end).strip();
    if (rest.startsWith("[")) {
      int close = rest.indexOf(']');
      if (close < 0) {
        return null;
      }
      rest = rest.substring(close + 1);
    }
    int marker = rest.indexOf(';');
    String version = (marker < 0 ? rest : rest.substring(0, marker)).strip();
    return new Declared(name, version.isEmpty() ? null : version, scope);
  }

  private static boolean isNameChar(char c, boolean first) {
    return (c >= 'a' && c <= 'z')
        || (c >= 'A' && c <= 'Z')
        || (c >= '0' && c <= '9')
        || (!first && (c == '.' || c == '_' || c == '-'));
  }
}
