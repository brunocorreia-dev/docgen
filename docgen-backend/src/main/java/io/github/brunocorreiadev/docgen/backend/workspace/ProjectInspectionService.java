package io.github.brunocorreiadev.docgen.backend.workspace;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInspection.Exclusions;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInspection.ExtensionCount;
import java.time.Clock;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Summarises what the file guardian lets DocGen read in a project (B2-T7).
 *
 * <p>Read-only and local: the repository is walked with the same rules as an analysis (ignore
 * files, sensitive files, size and depth limits), nothing is read beyond file metadata and nothing
 * is sent to a model. Shared by {@code docgen project inspect} and the API's inspection endpoint.
 */
@Service
public class ProjectInspectionService {

  /** Most extensions listed; the API contract caps the list at 20. */
  public static final int MAX_EXTENSIONS = 20;

  private final ProjectService projects;
  private final FileGuardian guardian;
  private final Clock clock;

  ProjectInspectionService(ProjectService projects, FileGuardian guardian, Clock clock) {
    this.projects = projects;
    this.guardian = guardian;
    this.clock = clock;
  }

  /**
   * Inspects the project's repository.
   *
   * @throws WorkspaceException with {@code PROJECT_NOT_FOUND} for an unknown id
   */
  public ProjectInspection inspect(UUID projectId) {
    ThreadGuard.requireNotUiThread("inspect project");
    OpenedProject opened = projects.open(projectId);
    if (opened.repositoryStatus() != RepositoryStatus.AVAILABLE) {
      // A moved or unreadable repository is a normal state to report, not an error.
      return new ProjectInspection(
          projectId,
          opened.repositoryStatus(),
          0,
          0,
          false,
          new Exclusions(0, Map.of()),
          List.of(),
          clock.instant());
    }
    return summarise(projectId, guardian.inventory(opened.project()));
  }

  private ProjectInspection summarise(UUID projectId, Inventory inventory) {
    long bytes = inventory.files().stream().mapToLong(InventoryEntry::size).sum();
    return new ProjectInspection(
        projectId,
        RepositoryStatus.AVAILABLE,
        inventory.files().size(),
        bytes,
        inventory.truncated(),
        exclusions(inventory.excluded()),
        extensions(inventory.files()),
        clock.instant());
  }

  private static Exclusions exclusions(List<ExcludedEntry> excluded) {
    Map<ExclusionReason, Integer> byReason = new EnumMap<>(ExclusionReason.class);
    for (ExcludedEntry entry : excluded) {
      byReason.merge(entry.reason(), 1, Integer::sum);
    }
    return new Exclusions(excluded.size(), Collections.unmodifiableMap(byReason));
  }

  /** Most frequent first; ties by extension so the order is stable from one run to the next. */
  static List<ExtensionCount> extensions(List<InventoryEntry> files) {
    Map<String, Integer> counts = new TreeMap<>();
    for (InventoryEntry file : files) {
      counts.merge(extensionOf(file.path()), 1, Integer::sum);
    }
    return counts.entrySet().stream()
        .sorted(
            Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
                .thenComparing(Map.Entry.comparingByKey()))
        .limit(MAX_EXTENSIONS)
        .map(entry -> new ExtensionCount(entry.getKey(), entry.getValue()))
        .toList();
  }

  /** Lower-case extension of the file name; "" for none and for dot files such as .editorconfig. */
  static String extensionOf(String relativePath) {
    String name = relativePath.substring(relativePath.lastIndexOf('/') + 1);
    int dot = name.lastIndexOf('.');
    return dot <= 0 || dot == name.length() - 1
        ? ""
        : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }
}
