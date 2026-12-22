package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisService;
import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.PackagedFile;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.OpenedProject;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * The architecture of a project (B6-T3, D-46): a deterministic map of the repository, kept in the
 * database and computed again only when a file DocGen may read changed.
 *
 * <p>Asking for it always walks the repository, which costs file names and sizes only. The stored
 * map answers when nothing changed, and also when the repository is away (an unplugged disk, a
 * moved folder), marked as stale.
 */
@Service
public class ArchitectureService {

  /**
   * Version of the stored map. Raise it when {@link ProjectMap} or what fills it changes, so that
   * maps stored by an older DocGen are computed again.
   */
  static final int FORMAT = 1;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final ProjectService projects;
  private final FileGuardian guardian;
  private final KnowledgeSnapshotRepository snapshots;
  private final AnalysisService analyses;
  private final Clock clock;

  /** One map at a time: two requests for a changed project would do the same work twice. */
  private final ReentrantLock lock = new ReentrantLock();

  ArchitectureService(
      ProjectService projects,
      FileGuardian guardian,
      KnowledgeSnapshotRepository snapshots,
      AnalysisService analyses,
      Clock clock) {
    this.projects = projects;
    this.guardian = guardian;
    this.snapshots = snapshots;
    this.analyses = analyses;
    this.clock = clock;
  }

  /**
   * The project's architecture, up to date with the repository when it can be read.
   *
   * @param refresh compute the map even if no file seems to have changed, for the rare change that
   *     keeps a file's size and modification time
   * @throws KnowledgeException with {@code REPOSITORY_UNAVAILABLE} when the repository cannot be
   *     read and no map was stored
   */
  public Architecture get(UUID projectId, boolean refresh) {
    ThreadGuard.requireNotUiThread("project architecture");
    OpenedProject opened = projects.open(projectId);
    lock.lock();
    try {
      Optional<KnowledgeSnapshot> stored =
          snapshots.findById(projectId).filter(s -> s.format() == FORMAT);
      if (opened.repositoryStatus() != RepositoryStatus.AVAILABLE) {
        return stored
            .map(snapshot -> architecture(projectId, snapshot, true))
            .orElseThrow(() ->
                new KnowledgeException(
                    Reason.REPOSITORY_UNAVAILABLE,
                    opened.repositoryStatus() == RepositoryStatus.MISSING
                        ? "it is no longer at its path"
                        : "it cannot be read"));
      }
      Inventory inventory = guardian.inventory(opened.project());
      String fingerprint = fingerprint(inventory);
      if (!refresh && stored.isPresent() && stored.get().fingerprint().equals(fingerprint)) {
        return architecture(projectId, stored.get(), false);
      }
      FileGuardian.Reader reader = guardian.reader(opened.project(), inventory);
      ProjectMap map =
          ProjectMapper.map(
              inventory, path -> reader.read(path).map(PackagedFile::content).orElse(null));
      // The database keeps microseconds: the answer now must equal the one read back later.
      Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
      store(
          new KnowledgeSnapshot(projectId, FORMAT, fingerprint, now, JSON.writeValueAsString(map)));
      return new Architecture(projectId, map, now, false, analyses.latest(projectId));
    } finally {
      lock.unlock();
    }
  }

  /**
   * The dependencies the manifests declare, from the same map as {@link #get}.
   *
   * @param manifest only the module of this manifest, or null for all of them
   * @throws KnowledgeException with {@code MODULE_NOT_FOUND}, or {@code REPOSITORY_UNAVAILABLE}
   */
  public ProjectDependencies dependencies(UUID projectId, String manifest) {
    Architecture architecture = get(projectId, false);
    List<ProjectMap.Module> modules =
        architecture.map().modules().stream()
            .filter(module -> manifest == null || module.manifest().equals(manifest))
            .toList();
    if (manifest != null && modules.isEmpty()) {
      throw new KnowledgeException(Reason.MODULE_NOT_FOUND, "no module has that manifest");
    }
    return new ProjectDependencies(
        projectId,
        architecture.generatedAt(),
        architecture.stale(),
        architecture.map().truncated(),
        modules);
  }

  private void store(KnowledgeSnapshot snapshot) {
    try {
      snapshots.saveAndFlush(snapshot);
    } catch (DataIntegrityViolationException e) {
      // The only constraint is the project: it was removed while its files were read.
      projects.open(snapshot.projectId());
      throw e;
    }
  }

  private Architecture architecture(UUID projectId, KnowledgeSnapshot snapshot, boolean stale) {
    return new Architecture(
        projectId,
        JSON.readValue(snapshot.content(), ProjectMap.class),
        snapshot.generatedAt(),
        stale,
        analyses.latest(projectId));
  }

  /** Changes when a file is added, removed, resized or rewritten; reads no content. */
  static String fingerprint(Inventory inventory) {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Every JDK has SHA-256", e);
    }
    for (InventoryEntry file : inventory.files()) {
      // NUL cannot be part of a path, so two different lists never give the same bytes.
      String line = file.path() + '\0' + file.size() + '\0' + file.modifiedNanos() + '\n';
      digest.update(line.getBytes(StandardCharsets.UTF_8));
    }
    digest.update((byte) (inventory.truncated() ? 1 : 0));
    return HexFormat.of().formatHex(digest.digest());
  }
}
