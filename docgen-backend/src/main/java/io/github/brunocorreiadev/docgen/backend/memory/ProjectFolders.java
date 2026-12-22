package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * The folder of each registered project under {@code DocGen/Projects/} (D-45): the slug of its
 * name, with the first 8 characters of the id added when two projects share a slug. A managed note
 * names its project by id in the frontmatter, so a folder that changes later (a rename, a second
 * project with the same name) does not move existing notes away from their project.
 */
@Component
class ProjectFolders {

  static final int MAX_SLUG_LENGTH = 60;

  private final ProjectService projects;

  ProjectFolders(ProjectService projects) {
    this.projects = projects;
  }

  /** Folder name of every registered project, by project id. */
  Map<UUID, String> byProject() {
    List<ProjectInfo> all = projects.list();
    Map<String, Long> uses =
        all.stream().collect(Collectors.groupingBy(p -> slug(p.name()), Collectors.counting()));
    Map<UUID, String> folders = new HashMap<>();
    for (ProjectInfo project : all) {
      String slug = slug(project.name());
      folders.put(
          project.id(),
          uses.get(slug) > 1 ? slug + "-" + project.id().toString().substring(0, 8) : slug);
    }
    return folders;
  }

  /** Project id of every folder name, for notes the user put in a project's folder. */
  Map<String, UUID> byFolder() {
    return byProject().entrySet().stream()
        .collect(Collectors.toMap(Map.Entry::getValue, Map.Entry::getKey, (a, b) -> a));
  }

  /** The folder of one project; null for a note without a project. */
  String of(UUID projectId) {
    if (projectId == null) {
      return null;
    }
    String folder = byProject().get(projectId);
    if (folder == null) {
      throw MemoryException.invalid("unknown project " + projectId);
    }
    return folder;
  }

  /**
   * ASCII, lower case, words joined by hyphens: "Integração Contábil" becomes {@code
   * integracao-contabil}. A name with no letter or digit left becomes {@code project}; a name
   * Windows reserves for a device ({@code con}, {@code nul}) gets {@code -project} added.
   */
  static String slug(String name) {
    String plain =
        Normalizer.normalize(name, Normalizer.Form.NFKD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
    if (plain.length() > MAX_SLUG_LENGTH) {
      plain = plain.substring(0, MAX_SLUG_LENGTH).replaceAll("-+$", "");
    }
    if (plain.isEmpty()) {
      return "project";
    }
    // A project called "con" or "nul" would get a folder Windows cannot create.
    return AuthorizedWriter.isValidRelativePath(plain) ? plain : plain + "-project";
  }
}
