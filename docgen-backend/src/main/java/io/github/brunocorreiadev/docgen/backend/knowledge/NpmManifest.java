package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.knowledge.Manifest.Declared;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads a {@code package.json}. */
final class NpmManifest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** The sections with dependencies and the scope each one means. */
  private static final Map<String, String> SECTIONS = new LinkedHashMap<>();

  static {
    SECTIONS.put("dependencies", "runtime");
    SECTIONS.put("devDependencies", "dev");
    SECTIONS.put("peerDependencies", "peer");
    SECTIONS.put("optionalDependencies", "optional");
  }

  private NpmManifest() {}

  /**
   * @param pnpmWorkspace whether a {@code pnpm-workspace.yaml} sits next to the file: its list of
   *     packages is not read, so the module is partial
   */
  static Manifest read(String content, boolean pnpmWorkspace) throws ManifestException {
    JsonNode root;
    try {
      root = JSON.readTree(content);
    } catch (JacksonException e) {
      throw new ManifestException("not valid JSON" + line(e));
    }
    if (!root.isObject()) {
      throw new ManifestException("not a JSON object");
    }
    List<Declared> dependencies = new ArrayList<>();
    SECTIONS.forEach((section, scope) -> {
      JsonNode entries = root.get(section);
      if (entries != null && entries.isObject()) {
        entries
            .properties()
            .forEach(entry ->
                dependencies.add(new Declared(entry.getKey(), string(entry.getValue()), scope)));
      }
    });

    String name = string(root.get("name"));
    List<String> commands = new ArrayList<>();
    JsonNode bin = root.get("bin");
    if (bin != null && bin.isObject()) {
      bin.properties().forEach(entry -> commands.add(entry.getKey()));
    } else if (string(bin) != null && name != null) {
      // A single command takes the package's name, without its scope.
      commands.add(RepositoryPaths.name(name));
    }

    JsonNode workspaces = root.get("workspaces");
    if (workspaces != null && workspaces.isObject()) {
      workspaces = workspaces.get("packages"); // Yarn's long form.
    }
    return new Manifest(
        name,
        string(root.get("version")),
        dependencies,
        strings(workspaces),
        null,
        commands,
        pnpmWorkspace);
  }

  /** Where parsing stopped; never the parser's message, which quotes the file. */
  static String line(JacksonException e) {
    return e.getLocation() == null ? "" : " (line " + e.getLocation().getLineNr() + ")";
  }

  static String string(JsonNode node) {
    if (node == null || !node.isString()) {
      return null;
    }
    String value = node.stringValue().strip();
    return value.isEmpty() ? null : value;
  }

  static List<String> strings(JsonNode node) {
    List<String> values = new ArrayList<>();
    if (node != null && node.isArray()) {
      for (JsonNode item : node) {
        String value = string(item);
        if (value != null) {
          values.add(value);
        }
      }
    }
    return values;
  }
}
