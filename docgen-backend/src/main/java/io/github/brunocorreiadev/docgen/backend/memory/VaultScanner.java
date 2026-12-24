package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventType;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Brings the catalog in line with the files of the vault (target architecture §7.3, D-45 item 1):
 * the file is the source of truth, the catalog keeps a copy of each body for search.
 *
 * <p>A file is read only when its size or modification time changed since the last scan, and its
 * row changes only when its hash did. A file with DocGen's frontmatter keeps its identity by the
 * {@code docgen_id} it carries: moved in Obsidian, it is the same note at a new path; copied, the
 * copy is the user's note. Any other Markdown file is indexed as the user's note, read-only for
 * DocGen. Folders outside {@code DocGen/} are read only when the user opted into them (D-40).
 *
 * <p>The caller holds the memory's lock. Work is committed in batches, so a scan stopped by an
 * error keeps what it did, and the next scan goes on from there.
 */
@Component
class VaultScanner {

  private static final Logger log = LoggerFactory.getLogger(VaultScanner.class);

  private static final int BATCH = 200;
  private static final int MAX_DEPTH = 32;
  private static final int MAX_PATH_LENGTH = 1000;

  private final JdbcTemplate jdbc;
  private final MemoryNoteRepository notes;
  private final NoteCatalog catalog;
  private final ProjectFolders folders;
  private final MemoryProperties properties;
  private final MemorySources sources;
  private final EventLog events;
  private final EntityManager entities;
  private final TransactionTemplate transactions;
  private final Clock clock;

  VaultScanner(
      JdbcTemplate jdbc,
      MemoryNoteRepository notes,
      NoteCatalog catalog,
      ProjectFolders folders,
      MemoryProperties properties,
      MemorySources sources,
      EventLog events,
      EntityManager entities,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.jdbc = jdbc;
    this.notes = notes;
    this.catalog = catalog;
    this.folders = folders;
    this.properties = properties;
    this.sources = sources;
    this.events = events;
    this.entities = entities;
    this.transactions = new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  private record Key(UUID sourceId, String path) {}

  /** A file the walk found. */
  private record Found(Key key, NoteStore store, long size, Instant modified) {}

  /** What the catalog knows of a file, without the body. */
  private record Known(UUID id, boolean managed, String fileHash, long size, Instant modified) {}

  /** The state of one scan. */
  private final class Scan {
    final Path root;
    final UUID vaultId;
    final Map<Key, Known> known;
    final Map<UUID, Key> managedAt = new HashMap<>();
    final Set<Key> present = new HashSet<>();
    final Map<String, UUID> projectByFolder;
    final Set<UUID> projectIds;
    final Instant now;
    int added;
    int updated;
    int removed;
    int skipped;

    Scan(Path root, UUID vaultId, Map<Key, Known> known, Map<UUID, String> projects) {
      this.root = root;
      this.vaultId = vaultId;
      this.known = known;
      this.projectIds = projects.keySet();
      this.projectByFolder = new HashMap<>();
      projects.forEach((id, folder) -> projectByFolder.put(folder, id));
      this.now = clock.instant();
      known.forEach((key, row) -> {
        if (row.managed() && key.sourceId().equals(vaultId)) {
          managedAt.put(row.id(), key);
        }
      });
    }
  }

  SyncReport scan(VaultState vault) {
    Path root = MarkdownVaultProvider.available(vault);
    List<Found> files = new ArrayList<>();
    int[] walkSkipped = {0};
    boolean truncated = walk(root, vault, files, walkSkipped);
    Scan scan =
        transactions.execute(
            status -> new Scan(root, vault.id(), known(vault), folders.byProject()));
    scan.skipped = walkSkipped[0];
    files.forEach(f -> scan.present.add(f.key()));

    for (int from = 0; from < files.size(); from += BATCH) {
      List<Found> batch = files.subList(from, Math.min(files.size(), from + BATCH));
      transactions.executeWithoutResult(status -> {
        batch.forEach(f -> process(scan, f));
        entities.flush();
        entities.clear();
      });
    }

    // Rows whose file is gone. When the walk stopped at the limit, a file it did not reach may
    // still be there: its row stays.
    transactions.executeWithoutResult(status -> {
      for (Map.Entry<Key, Known> entry : List.copyOf(scan.known.entrySet())) {
        Key key = entry.getKey();
        if (!scan.present.contains(key)
            && !(truncated && Files.exists(root.resolve(key.path()), LinkOption.NOFOLLOW_LINKS))) {
          catalog.remove(entry.getValue().id());
          scan.removed++;
        }
      }
      sources.synced(vault.id(), scan.now);
      if (scan.added + scan.updated + scan.removed > 0) {
        events.append(EventType.MEMORY_STATUS_CHANGED, null, Map.of("connected", true));
      }
    });
    log.info(
        "memory scan: {} files, {} added, {} updated, {} removed, {} skipped{}",
        files.size(),
        scan.added,
        scan.updated,
        scan.removed,
        scan.skipped,
        truncated ? ", stopped at the file limit" : "");
    return new SyncReport(
        files.size(), scan.added, scan.updated, scan.removed, scan.skipped, truncated, scan.now);
  }

  // ---------------------------------------------------------------------------------------------

  private void process(Scan scan, Found found) {
    Key key = found.key();
    Known row = scan.known.get(key);
    if (row != null && row.size() == found.size() && row.modified().equals(found.modified())) {
      return; // unchanged since the last scan
    }
    VaultFiles.Read read;
    try {
      read = VaultFiles.read(scan.root, key.path(), properties.maxFileBytes());
    } catch (VaultFiles.Unreadable e) {
      log.debug("memory scan: skipped a file ({})", e.getMessage());
      scan.skipped++;
      if (row != null) {
        forget(scan, key, row);
      }
      return;
    } catch (UncheckedIOException e) {
      log.debug("memory scan: could not read a file ({})", e.getCause().getClass().getSimpleName());
      scan.skipped++;
      return; // the row, if any, stays as it was
    }
    if (row != null && read.facts().sha256().equals(row.fileHash())) {
      // Touched, not changed (a sync tool, a "save" without edits): only the facts move.
      MemoryNote note = load(row.id());
      note.placedIn(found.store(), key.sourceId(), key.path(), read.facts());
      scan.known.put(key, known(note));
      return;
    }

    Frontmatter frontmatter = Frontmatter.parse(read.text());
    Frontmatter.Managed managed = found.store() == NoteStore.VAULT ? frontmatter.managed() : null;
    if (managed != null && foundManaged(scan, found, row, managed, frontmatter, read.facts())) {
      return;
    }
    // The user's note: indexed, never written by DocGen.
    if (row != null && !row.managed()) {
      MemoryNote note = load(row.id());
      note.found(
          null, projectOf(scan, found), NoteFiles.titleOf(key.path()), frontmatter.body(), null);
      note.placedIn(found.store(), key.sourceId(), key.path(), read.facts());
      note.touched(scan.now);
      catalog.save(note);
      scan.known.put(key, known(note));
      scan.updated++;
      return;
    }
    if (row != null) {
      // A file DocGen wrote that lost its frontmatter, or now holds another note: the old row goes.
      forget(scan, key, row);
    }
    MemoryNote note =
        MemoryNote.external(UUID.randomUUID(), found.store(), key.sourceId(), scan.now);
    note.found(
        null, projectOf(scan, found), NoteFiles.titleOf(key.path()), frontmatter.body(), null);
    note.placedIn(found.store(), key.sourceId(), key.path(), read.facts());
    catalog.save(note);
    scan.known.put(key, known(note));
    scan.added++;
  }

  /**
   * A file with DocGen's frontmatter. Returns false when it is a copy of a note that is still in
   * its own file: the copy is then the user's note.
   */
  private boolean foundManaged(
      Scan scan,
      Found found,
      Known row,
      Frontmatter.Managed managed,
      Frontmatter frontmatter,
      FileFacts facts) {
    Key key = found.key();
    Key owner = scan.managedAt.get(managed.id());
    UUID projectId =
        managed.projectId() != null && scan.projectIds.contains(managed.projectId())
            ? managed.projectId()
            : projectOf(scan, found);
    if (key.equals(owner)) {
      MemoryNote note = load(managed.id());
      update(scan, note, managed, projectId, frontmatter, found, facts);
      return true;
    }
    if (owner != null && scan.present.contains(owner)) {
      return false; // a copy
    }
    MemoryNote kept = owner == null ? notes.findById(managed.id()).orElse(null) : null;
    boolean unrecorded = kept != null && isFileOf(kept, managed);
    if (kept != null && !unrecorded) {
      return false; // the id belongs to a note kept elsewhere (the database): this file is a copy
    }
    if (row != null) {
      forget(scan, key, row);
    }
    if (unrecorded) {
      update(scan, kept, managed, projectId, frontmatter, found, facts);
      scan.managedAt.put(managed.id(), key);
      return true;
    }
    if (owner != null) {
      // Moved or renamed in the vault: same note, new path.
      scan.known.remove(owner);
      MemoryNote note = load(managed.id());
      update(scan, note, managed, projectId, frontmatter, found, facts);
      scan.managedAt.put(managed.id(), key);
      return true;
    }
    // A note DocGen wrote that the catalog does not know: the vault was connected again.
    UUID taskId = taskExists(managed.taskId()) ? managed.taskId() : null;
    MemoryNote note =
        MemoryNote.adopted(managed.id(), managed.origin(), taskId, managed.created(), scan.now);
    note.found(
        managed.category(), projectId, managed.title(), frontmatter.body(), managed.writtenHash());
    note.placedIn(NoteStore.VAULT, key.sourceId(), key.path(), facts);
    catalog.save(note);
    scan.managedAt.put(managed.id(), key);
    scan.known.put(key, known(note));
    scan.added++;
    return true;
  }

  /**
   * Whether a file is the one DocGen wrote for a note the database still has, and stopped before it
   * recorded where: it was written with the very text of the note. The user may have edited it
   * since.
   */
  private static boolean isFileOf(MemoryNote note, Frontmatter.Managed managed) {
    return note.store() == NoteStore.INTERNAL
        && note.state() == NoteState.ACTIVE
        && note.bodyHash().equals(managed.writtenHash());
  }

  private void update(
      Scan scan,
      MemoryNote note,
      Frontmatter.Managed managed,
      UUID projectId,
      Frontmatter frontmatter,
      Found found,
      FileFacts facts) {
    note.found(
        managed.category(), projectId, managed.title(), frontmatter.body(), managed.writtenHash());
    note.placedIn(NoteStore.VAULT, found.key().sourceId(), found.key().path(), facts);
    note.touched(scan.now);
    catalog.save(note);
    scan.known.put(found.key(), known(note));
    scan.updated++;
  }

  private void forget(Scan scan, Key key, Known row) {
    catalog.remove(row.id());
    scan.known.remove(key);
    scan.managedAt.remove(row.id(), key);
    scan.removed++;
  }

  /** The project of a file under {@code DocGen/Projects/<folder>/}; null anywhere else. */
  private static UUID projectOf(Scan scan, Found found) {
    if (found.store() != NoteStore.VAULT) {
      return null;
    }
    String[] parts = found.key().path().split("/");
    if (parts.length >= 4 && parts[1].equals(MemoryCategory.PROJECTS_FOLDER)) {
      return scan.projectByFolder.get(parts[2]);
    }
    return null;
  }

  private boolean taskExists(UUID taskId) {
    return taskId != null
        && jdbc.queryForObject("SELECT COUNT(*) FROM task WHERE id = ?", Long.class, taskId) > 0;
  }

  private MemoryNote load(UUID id) {
    return notes.findById(id).orElseThrow(() -> MemoryException.notFound(id));
  }

  private static Known known(MemoryNote note) {
    return new Known(
        note.id(), note.isManaged(), note.fileHash(), note.fileSize(), note.fileModified());
  }

  private Map<Key, Known> known(VaultState vault) {
    Map<Key, Known> rows = new HashMap<>();
    jdbc.query(
        "SELECT n.id, n.source_id, n.path, n.managed, n.file_hash, n.file_size, n.file_modified"
            + " FROM memory_note n JOIN memory_source s ON s.id = n.source_id"
            + " WHERE s.id = ? OR s.vault_id = ?",
        rs -> {
          rows.put(
              new Key(rs.getObject(2, UUID.class), rs.getString(3)),
              new Known(
                  rs.getObject(1, UUID.class),
                  rs.getBoolean(4),
                  rs.getString(5),
                  rs.getLong(6),
                  rs.getObject(7, Timestamp.class).toInstant()));
        },
        vault.id(),
        vault.id());
    return rows;
  }

  // ---------------------------------------------------------------------------------------------

  /**
   * Lists the Markdown files of {@code DocGen/} and of the included folders, without following a
   * link and skipping hidden names ({@code .obsidian}, {@code .trash}). Returns whether the walk
   * stopped at the file limit.
   */
  private boolean walk(Path root, VaultState vault, List<Found> files, int[] skipped) {
    List<Found> sink = files;
    boolean truncated =
        walkOne(root, vault.namespace(), vault.id(), NoteStore.VAULT, sink, skipped, true);
    for (VaultState.Folder folder : vault.folders()) {
      if (truncated) {
        break;
      }
      truncated =
          walkOne(
              root,
              root.resolve(folder.location()),
              folder.id(),
              NoteStore.FOLDER,
              sink,
              skipped,
              false);
    }
    return truncated;
  }

  private boolean walkOne(
      Path root,
      Path start,
      UUID sourceId,
      NoteStore store,
      List<Found> files,
      int[] skipped,
      boolean required) {
    if (Files.isSymbolicLink(start) || !Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) {
      if (required) {
        throw new MemoryException(
            MemoryException.Reason.VAULT_UNAVAILABLE, "the DocGen folder of the vault is missing");
      }
      log.warn("memory scan: an included folder is missing or is a link; it was skipped");
      return false;
    }
    boolean[] truncated = {false};
    try {
      Path startReal = start.toRealPath();
      if (!startReal.startsWith(root)) {
        log.warn("memory scan: an included folder leads outside the vault; it was skipped");
        return false;
      }
      Files.walkFileTree(
          start,
          Set.of(),
          MAX_DEPTH,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes)
                throws IOException {
              if (!dir.equals(start) && hidden(dir)) {
                return FileVisitResult.SKIP_SUBTREE;
              }
              // A Windows junction looks like a folder: its real path gives it away.
              return dir.toRealPath().startsWith(startReal)
                  ? FileVisitResult.CONTINUE
                  : FileVisitResult.SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
              if (hidden(file) || !attributes.isRegularFile() || !markdown(file)) {
                return FileVisitResult.CONTINUE;
              }
              String path = relative(root, file);
              if (path.length() > MAX_PATH_LENGTH) {
                skipped[0]++;
                return FileVisitResult.CONTINUE;
              }
              if (files.size() >= properties.maxFiles()) {
                truncated[0] = true;
                return FileVisitResult.TERMINATE;
              }
              files.add(
                  new Found(
                      new Key(sourceId, path),
                      store,
                      attributes.size(),
                      VaultFiles.modified(attributes)));
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
              skipped[0]++;
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (IOException e) {
      throw MarkdownVaultProvider.unavailable(e);
    }
    return truncated[0];
  }

  private static boolean hidden(Path path) {
    Path name = path.getFileName();
    return name != null && name.toString().startsWith(".");
  }

  private static boolean markdown(Path file) {
    return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(NoteFiles.EXTENSION);
  }

  /** The vault-relative path, '/'-separated on every system. */
  static String relative(Path root, Path file) {
    StringBuilder path = new StringBuilder();
    for (Path element : root.relativize(file)) {
      if (!path.isEmpty()) {
        path.append('/');
      }
      path.append(element);
    }
    return path.toString();
  }
}
