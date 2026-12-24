package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventType;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathPolicy;
import io.github.brunocorreiadev.docgen.backend.search.Terms;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a user can do with the memory, and what the agents may ask of it (target architecture,
 * section 7; ADR 0016; D-45). The CLI and the REST API call this class.
 *
 * <p>Every change runs under one lock and in one transaction: the catalog row, the file a provider
 * writes and the audit record. A file is written before its row is committed; if the commit then
 * fails, the file carries its own id in the frontmatter, and the next scan of the vault puts it
 * back in the catalog. What a task leaves is the exception ({@link #endOfTask}): it must not
 * outlive a transaction that fails, so its files come after the commit.
 *
 * <p>Who may write what (D-45, 4 and 5): the user writes directly, always against the version they
 * read. An agent writes directly only in the automatic categories, and never over a note the user
 * changed outside DocGen; anything else it writes is a proposal, kept in the database and out of
 * the search until the user approves it. Text from notes, files and models is data: nothing here
 * lets it widen these rules.
 */
@Service
public class MemoryService {

  private static final Logger log = LoggerFactory.getLogger(MemoryService.class);

  /** Most folders outside {@code DocGen/} a user may include (D-40). */
  public static final int MAX_INCLUDED_FOLDERS = 20;

  /** Notes with this share of their words in common say the same (D-49). */
  private static final double SIMILAR = 0.6;

  /** Far more than an agent's note has; bounds the query. */
  private static final int MAX_COMPARED_TERMS = 1000;

  private final MemoryNoteRepository notes;
  private final NoteSearch search;
  private final LexicalIndex index;
  private final NoteCatalog catalog;
  private final InternalMemoryProvider internal;
  private final MarkdownVaultProvider vaultProvider;
  private final MemorySources sources;
  private final VaultScanner scanner;
  private final RepositoryPathPolicy pathPolicy;
  private final MemoryProperties properties;
  private final ProjectFolders folders;
  private final ProjectService projects;
  private final TaskService tasks;
  private final AuditService audit;
  private final EventLog events;
  private final Clock clock;
  private final TransactionTemplate transactions;
  private final TransactionTemplate reads;

  // One writer at a time: two writes of the same note, or a write during a scan, would otherwise
  // race on the same file. Taken before the transaction starts, never inside it.
  private final ReentrantLock lock = new ReentrantLock();

  MemoryService(
      MemoryNoteRepository notes,
      NoteSearch search,
      LexicalIndex index,
      NoteCatalog catalog,
      InternalMemoryProvider internal,
      MarkdownVaultProvider vaultProvider,
      MemorySources sources,
      VaultScanner scanner,
      RepositoryPathPolicy pathPolicy,
      MemoryProperties properties,
      ProjectFolders folders,
      ProjectService projects,
      TaskService tasks,
      AuditService audit,
      EventLog events,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.notes = notes;
    this.search = search;
    this.index = index;
    this.catalog = catalog;
    this.internal = internal;
    this.vaultProvider = vaultProvider;
    this.sources = sources;
    this.scanner = scanner;
    this.pathPolicy = pathPolicy;
    this.properties = properties;
    this.folders = folders;
    this.projects = projects;
    this.tasks = tasks;
    this.audit = audit;
    this.events = events;
    this.clock = clock;
    this.transactions = new TransactionTemplate(transactionManager);
    this.reads = new TransactionTemplate(transactionManager);
    this.reads.setReadOnly(true);
  }

  /**
   * Records a note the user wrote. It is part of the memory at once: the user is its author, so
   * there is nothing to approve.
   *
   * @throws MemoryException {@code NOTE_EXISTS} when a note with the same category, project and
   *     title exists
   */
  public NoteDetail create(NoteContent content) {
    NoteContent checked = checked(content);
    return locked(() -> {
      requireNoDuplicate(checked, null);
      MemoryNote note =
          MemoryNote.managed(
              UUID.randomUUID(), NoteState.ACTIVE, checked, NoteOrigin.USER, null, now());
      placeNew(note);
      save(note);
      record(Actor.USER, "MEMORY_NOTE_CREATED", note, null, Map.of());
      return NoteDetail.of(note);
    });
  }

  /**
   * Changes a note's title or body for the user, against the version they read. The note stays
   * where it is: a note kept in the database is not moved to the vault by an edit (D-45, 9), and a
   * note in the vault keeps its file name, so links to it in Obsidian keep working.
   *
   * @throws MemoryException {@code NOTE_CONFLICT} when the note changed after the version named by
   *     {@code baseHash}; {@code NOTE_READ_ONLY} for a note DocGen does not manage; {@code
   *     INVALID_STATE} for a proposal, which is approved or rejected instead
   */
  public NoteDetail update(UUID id, NoteUpdate update) {
    Objects.requireNonNull(id, "id");
    requireChange(update);
    return locked(() -> {
      MemoryNote note = writable(id, update.baseHash());
      NoteContent changed = changed(note, update);
      if (changed.equals(note.contentOf())) {
        return NoteDetail.of(note);
      }
      note.content(changed);
      placeAgain(note);
      note.touched(now());
      save(note);
      record(Actor.USER, "MEMORY_NOTE_UPDATED", note, null, Map.of());
      return NoteDetail.of(note);
    });
  }

  /**
   * Records what a task leaves in the memory together with the end of the task (D-49). {@code work}
   * runs in one transaction and ends the task in it: when it throws, because the task was cancelled
   * first for instance, no note was ever written. So a note never says of a task what did not come
   * true. Keep the work short: whatever a model has to say was said before.
   *
   * <p>A file cannot be taken back with a transaction, so nothing goes to the vault before this one
   * commits. The notes go there right after it; until then, and when the vault cannot be reached,
   * the database has them (see {@link #placeWaiting}).
   */
  public void endOfTask(UUID projectId, UUID taskId, Consumer<TaskNotes> work) {
    Objects.requireNonNull(taskId, "taskId");
    requireTask(taskId);
    refresh(); // The user may have changed the task's report in the vault.
    lock.lock();
    try {
      EndNotes notes = new EndNotes(projectId, taskId);
      transactions.executeWithoutResult(status -> work.accept(notes));
      notes.forVault.forEach(this::placeInVault);
    } finally {
      lock.unlock();
    }
  }

  /** The caller holds the lock and is in the transaction that also ends the task. */
  private final class EndNotes implements TaskNotes {

    private final UUID projectId;
    private final UUID taskId;

    /** What to write in the vault once the transaction has committed. */
    private final Map<UUID, NoteContent> forVault = new LinkedHashMap<>();

    EndNotes(UUID projectId, UUID taskId) {
      this.projectId = projectId;
      this.taskId = taskId;
    }

    @Override
    public void report(String title, String body) {
      NoteContent checked =
          checked(new NoteContent(MemoryCategory.SESSION, projectId, title, body));
      MemoryNote report =
          notes
              .findByTaskIdAndOriginAndCategory(taskId, NoteOrigin.TASK, MemoryCategory.SESSION)
              .stream()
              .findFirst()
              .orElse(null);
      if (report == null) {
        add(checked, Actor.SYSTEM, NoteOrigin.TASK, taskId, this::placeLater);
        return;
      }
      if (report.editedOutside() || checked.equals(report.contentOf())) {
        return;
      }
      if (report.store() == NoteStore.VAULT) {
        forVault.put(report.id(), checked);
        return;
      }
      report.content(checked);
      placeAgain(report);
      report.touched(now());
      save(report);
      record(Actor.SYSTEM, "MEMORY_NOTE_UPDATED", report, taskId, Map.of());
    }

    @Override
    public Optional<NoteInfo> similar(NoteContent content) {
      return findSimilar(checked(content));
    }

    @Override
    public NoteInfo write(NoteContent content) {
      return add(checked(content), Actor.AGENT, NoteOrigin.AGENT, taskId, this::placeLater).info();
    }

    @Override
    public boolean vaultOutOfReach() {
      return !forVault.isEmpty() && sources.vault().filter(MemoryService::reachable).isEmpty();
    }

    /** A new note starts in the database. */
    private void placeLater(MemoryNote note) {
      if (sources.vault().isPresent()) {
        forVault.put(note.id(), note.contentOf());
      }
    }
  }

  /** What {@link TaskNotes#similar} answers; in the caller's transaction. */
  private Optional<NoteInfo> findSimilar(NoteContent content) {
    Optional<MemoryNote> named =
        notes
            .findByTitleKeyAndProjectId(NoteText.titleKey(content.title()), content.projectId())
            .stream()
            .filter(note -> note.revisionOf() == null && note.category() != MemoryCategory.SESSION)
            .findFirst();
    if (named.isPresent()) {
      return named.map(NoteInfo::of);
    }
    Set<String> terms =
        IndexedText.of(content.title(), content.body()).frequencies().keySet().stream()
            .limit(MAX_COMPARED_TERMS)
            .collect(Collectors.toSet());
    // The share of the words of both that they have in common.
    return index.sharing(terms, content.projectId()).stream()
        .filter(other -> other.shared() >= SIMILAR * (terms.size() + other.own() - other.shared()))
        .max(Comparator.comparingInt(LexicalIndex.Shared::shared))
        .flatMap(other -> notes.findById(other.noteId()))
        .map(NoteInfo::of);
  }

  /** The notes agents proposed or wrote while they worked on a task. */
  public List<NoteInfo> agentNotes(UUID taskId) {
    return reads.execute(status ->
        notes.findByTaskIdAndOrigin(taskId, NoteOrigin.AGENT).stream().map(NoteInfo::of).toList());
  }

  /**
   * Records a note for an agent. In an automatic category ({@code
   * docgen.memory.automatic-categories}) it is part of the memory at once; in any other category it
   * is a proposal the user approves or rejects. Check the returned state.
   *
   * @param taskId the task the agent is working on, or null outside a task
   * @throws MemoryException {@code NOTE_EXISTS} when a note or a proposal with the same category,
   *     project and title exists: the agent revises that one instead
   */
  public NoteDetail agentWrite(NoteContent content, UUID taskId) {
    NoteContent checked = checked(content);
    requireTask(taskId);
    return locked(() -> add(checked, Actor.AGENT, NoteOrigin.AGENT, taskId, this::placeNew));
  }

  /**
   * A new note nobody typed: part of the memory at once only in an automatic category.
   *
   * @param place decides where a note that is part of the memory goes
   */
  private NoteDetail add(
      NoteContent checked,
      Actor actor,
      NoteOrigin origin,
      UUID taskId,
      Consumer<MemoryNote> place) {
    requireNoDuplicate(checked, null);
    boolean direct = automatic(checked.category());
    MemoryNote note =
        MemoryNote.managed(
            UUID.randomUUID(),
            direct ? NoteState.ACTIVE : NoteState.PROPOSED,
            checked,
            origin,
            taskId,
            now());
    if (direct) {
      place.accept(note);
    }
    save(note);
    record(actor, direct ? "MEMORY_NOTE_CREATED" : "MEMORY_NOTE_PROPOSED", note, taskId, Map.of());
    return NoteDetail.of(note);
  }

  /**
   * Changes a note for an agent, against the version the agent read. The change is made at once
   * only in an automatic category and only if the user has not changed the note outside DocGen;
   * otherwise it becomes a proposed revision, and the note is left as it is until the user approves
   * it.
   *
   * @param taskId the task the agent is working on, or null outside a task
   * @throws MemoryException {@code NOTE_CONFLICT} when the note changed after the version named by
   *     {@code baseHash}: the agent reads it again; {@code NOTE_READ_ONLY} for a note DocGen does
   *     not manage
   */
  public NoteDetail agentRevise(UUID id, NoteUpdate update, UUID taskId) {
    Objects.requireNonNull(id, "id");
    requireChange(update);
    requireTask(taskId);
    return locked(() -> {
      MemoryNote note = writable(id, update.baseHash());
      NoteContent changed = changed(note, update);
      if (changed.equals(note.contentOf())) {
        return NoteDetail.of(note);
      }
      if (automatic(note.category()) && !note.editedOutside()) {
        note.content(changed);
        placeAgain(note);
        note.touched(now());
        save(note);
        record(Actor.AGENT, "MEMORY_NOTE_UPDATED", note, taskId, Map.of());
        return NoteDetail.of(note);
      }
      MemoryNote proposal =
          MemoryNote.managed(
              UUID.randomUUID(), NoteState.PROPOSED, changed, NoteOrigin.AGENT, taskId, now());
      proposal.revisionOf(note.id(), note.bodyHash());
      save(proposal);
      record(
          Actor.AGENT,
          "MEMORY_NOTE_PROPOSED",
          proposal,
          taskId,
          Map.of("revisionOf", note.id().toString()));
      return NoteDetail.of(proposal);
    });
  }

  /**
   * Approves a proposal. A new note becomes part of the memory, in the vault if one is connected. A
   * revision is applied to its note, provided the note has not changed since the proposal was made;
   * the proposal is then gone and the note's detail is returned.
   *
   * @throws MemoryException {@code INVALID_STATE} when the note is not a proposal; {@code
   *     NOTE_CONFLICT} when the note a revision would change has changed since: reject the revision
   *     and let the agent propose it again on the current text
   */
  public NoteDetail approve(UUID proposalId) {
    Objects.requireNonNull(proposalId, "proposalId");
    return locked(() -> {
      MemoryNote proposal = proposal(proposalId);
      if (proposal.revisionOf() == null) {
        requireNoDuplicate(proposal.contentOf(), proposal.id());
        proposal.activate();
        placeNew(proposal);
        proposal.touched(now());
        save(proposal);
        record(Actor.USER, "MEMORY_PROPOSAL_APPROVED", proposal, proposal.taskId(), Map.of());
        return NoteDetail.of(proposal);
      }
      MemoryNote note = load(proposal.revisionOf());
      if (!note.bodyHash().equals(proposal.baseHash())) {
        throw new MemoryException(
            MemoryException.Reason.NOTE_CONFLICT,
            "the note changed after this revision was proposed");
      }
      requireNoDuplicate(proposal.contentOf(), note.id());
      note.content(proposal.contentOf());
      placeAgain(note);
      note.touched(now());
      save(note);
      catalog.remove(proposal.id());
      record(
          Actor.USER,
          "MEMORY_PROPOSAL_APPROVED",
          note,
          proposal.taskId(),
          Map.of("proposalId", proposal.id().toString()));
      return NoteDetail.of(note);
    });
  }

  /**
   * Rejects a proposal: it is deleted, and the audit trail keeps the fact (D-45, 4). Nothing was
   * ever written for it outside the database.
   *
   * @throws MemoryException {@code INVALID_STATE} when the note is not a proposal
   */
  public void reject(UUID proposalId) {
    Objects.requireNonNull(proposalId, "proposalId");
    locked(() -> {
      MemoryNote proposal = proposal(proposalId);
      Map<String, Object> detail =
          proposal.revisionOf() == null
              ? Map.of()
              : Map.of("revisionOf", proposal.revisionOf().toString());
      catalog.remove(proposal.id());
      record(Actor.USER, "MEMORY_PROPOSAL_REJECTED", proposal, proposal.taskId(), detail);
      return null;
    });
  }

  public NoteDetail get(UUID id) {
    Objects.requireNonNull(id, "id");
    return reads.execute(status -> NoteDetail.of(load(id)));
  }

  /**
   * Notes, proposals included, whose id starts with {@code prefix}, for the short ids the CLI
   * prints. The same filter as {@code GET /memory/notes?idPrefix=}, so a short id resolves the same
   * way in process and against the server. At most {@code max} come back: the caller only needs to
   * tell "one" from "several".
   *
   * @throws MemoryException {@code INVALID_INPUT} for a prefix that is empty or not hex digits and
   *     dashes
   */
  public List<NoteInfo> findByIdPrefix(String prefix, int max) {
    // null would mean "every id"; here it is a prefix nobody typed, so it is refused like "".
    String text = prefix == null ? "" : prefix;
    return list(NoteQuery.firstPage().withLimit(max).withIdPrefix(text)).items();
  }

  public NotePage list(NoteQuery query) {
    Objects.requireNonNull(query, "query");
    refresh();
    NoteCursor.Position after = query.cursor() == null ? null : NoteCursor.decode(query.cursor());
    return reads.execute(status -> {
      List<MemoryNote> rows = search.page(query, after);
      boolean more = rows.size() > query.limit();
      List<MemoryNote> page = more ? rows.subList(0, query.limit()) : rows;
      String next = null;
      if (more) {
        MemoryNote last = page.get(page.size() - 1);
        next = NoteCursor.encode(last.updatedAt(), last.id());
      }
      return new NotePage(page.stream().map(NoteInfo::of).toList(), next);
    });
  }

  /**
   * Finds ACTIVE notes by their words, ranked by BM25 (D-41). The text is folded the same way as
   * the notes, so "autenticacao" finds "Autenticação".
   *
   * @throws MemoryException {@code INVALID_INPUT} when the text has no searchable word, only stop
   *     words or punctuation
   */
  public SearchResult search(MemorySearch query) {
    Objects.requireNonNull(query, "query");
    List<String> terms =
        Terms.of(query.text()).stream().distinct().limit(LexicalIndex.MAX_QUERY_TERMS).toList();
    if (terms.isEmpty()) {
      throw MemoryException.invalid("the search text has no word to look for");
    }
    refresh();
    return reads.execute(status -> {
      List<LexicalIndex.Scored> scored =
          index.search(terms, query.projectId(), query.category(), query.limit());
      Map<UUID, MemoryNote> found = new HashMap<>();
      notes
          .findAllById(scored.stream().map(LexicalIndex.Scored::noteId).toList())
          .forEach(n -> found.put(n.id(), n));
      Set<String> wanted = Set.copyOf(terms);
      List<SearchResult.Hit> hits = new ArrayList<>(scored.size());
      for (LexicalIndex.Scored s : scored) {
        MemoryNote note = found.get(s.noteId());
        if (note != null) {
          hits.add(
              new SearchResult.Hit(NoteInfo.of(note), s.score(), Snippets.of(note.body(), wanted)));
        }
      }
      return new SearchResult(terms, hits);
    });
  }

  // --- The vault ---------------------------------------------------------------------------------

  /** The memory's state. With a vault connected, a scan older than the sync interval runs first. */
  public MemoryStatus status() {
    refresh();
    return reads.execute(status -> statusNow());
  }

  /**
   * The memory's state as the catalog has it, without a scan. For the system status, which the GUI
   * polls: a scan there would walk the vault on every poll. Whether the vault is reachable is still
   * checked, with one look at its folder.
   */
  public MemoryStatus snapshot() {
    return reads.execute(status -> statusNow());
  }

  /**
   * Connects a vault (target architecture §7.2, D-40), or changes the included folders of the
   * connected one. DocGen creates its {@code DocGen/} namespace and the four folders in it, then
   * scans the vault. Notes kept in the database move to the vault only if the request says so; new
   * notes go to the vault from now on.
   *
   * @throws MemoryException {@code INVALID_VAULT_PATH} for a path the file guardian refuses (a
   *     system folder, the home folder, the data folder) or an included folder that is not a plain
   *     folder of the vault; {@code INVALID_STATE} when another vault is connected; {@code
   *     VAULT_UNAVAILABLE} when this process cannot express the names of its files
   */
  public VaultConnected connect(VaultConnection request) {
    Objects.requireNonNull(request, "request");
    MarkdownVaultProvider.requireUnicodeFileNames();
    Path root = vaultPath(request.path());
    List<String> included = includedFolders(root, request.includedFolders());
    lock.lock();
    try {
      VaultState current = reads.execute(status -> sources.vault().orElse(null));
      if (current != null && !current.root().equals(root)) {
        throw new MemoryException(
            MemoryException.Reason.INVALID_STATE,
            "another vault is connected; disconnect it first");
      }
      prepareNamespace(root);
      transactions.executeWithoutResult(status -> {
        UUID id = current == null ? sources.addVault(root, now()) : current.id();
        sources.replaceFolders(id, included, now());
      });
      int exported = request.exportInternalNotes() ? exportInternalNotes() : 0;
      VaultState vault = reads.execute(status -> sources.vault().orElseThrow());
      SyncReport sync = scanner.scan(vault);
      return transactions.execute(status -> {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reconnected", current != null);
        detail.put("includedFolders", included.size());
        detail.put("exported", exported);
        audit.record(Actor.USER, "MEMORY_VAULT_CONNECTED", null, null, detail);
        events.append(EventType.MEMORY_STATUS_CHANGED, null, Map.of("connected", true));
        return new VaultConnected(statusNow(), exported, sync);
      });
    } finally {
      lock.unlock();
    }
  }

  /**
   * Disconnects the vault: DocGen forgets it, its included folders and the notes found in them. The
   * files stay in the vault, untouched; connecting it again finds them, with the same ids. Notes
   * kept in the database stay.
   */
  public MemoryStatus disconnect() {
    return locked(() -> {
      VaultState vault = sources.vault().orElseThrow(MemoryService::notConnected);
      long forgotten =
          notes.findBySourceId(vault.id()).size()
              + vault.folders().stream().mapToLong(f -> notes.findBySourceId(f.id()).size()).sum();
      sources.removeVault(vault.id());
      Map<String, Object> detail = new LinkedHashMap<>();
      detail.put("forgottenNotes", forgotten);
      audit.record(Actor.USER, "MEMORY_VAULT_DISCONNECTED", null, null, detail);
      events.append(EventType.MEMORY_STATUS_CHANGED, null, Map.of("connected", false));
      return statusNow();
    });
  }

  /**
   * Scans the vault now: notes created, edited, moved or removed in Obsidian reach the catalog.
   *
   * @throws MemoryException {@code VAULT_NOT_CONNECTED}, or {@code VAULT_UNAVAILABLE} when the
   *     vault cannot be read
   */
  public SyncReport sync() {
    lock.lock();
    try {
      VaultState vault =
          reads.execute(status -> sources.vault()).orElseThrow(MemoryService::notConnected);
      SyncReport report = scanner.scan(vault);
      placeWaiting(vault);
      return report;
    } finally {
      lock.unlock();
    }
  }

  // ---------------------------------------------------------------------------------------------

  /**
   * Saves a note and its terms. The row is flushed first: the terms refer to it, and the index
   * writes them with plain SQL in the same transaction.
   */
  private void save(MemoryNote note) {
    catalog.save(note);
  }

  /** Checks text written through DocGen, the category's project rule and the project itself. */
  private NoteContent checked(NoteContent content) {
    Objects.requireNonNull(content, "content");
    MemoryCategory category = content.category();
    if (category == null) {
      throw MemoryException.invalid("category is missing");
    }
    UUID projectId = content.projectId();
    switch (category.projectRule()) {
      case REQUIRED -> {
        if (projectId == null) {
          throw MemoryException.invalid(category + " notes are about a project: projectId");
        }
      }
      case NONE -> {
        if (projectId != null) {
          throw MemoryException.invalid(category + " notes are global: no projectId");
        }
      }
      case OPTIONAL -> {
        // either
      }
    }
    if (projectId != null) {
      projects.open(projectId); // PROJECT_NOT_FOUND for an unknown project
    }
    return new NoteContent(
        category, projectId, NoteText.title(content.title()), NoteText.body(content.body()));
  }

  /**
   * The natural key of D-45: one note per category, project and folded title. {@code self} is the
   * note being changed, which does not count against itself.
   */
  private void requireNoDuplicate(NoteContent content, UUID self) {
    List<UUID> same =
        notes
            .findByTitleKeyAndCategory(NoteText.titleKey(content.title()), content.category())
            .stream()
            .filter(n -> Objects.equals(n.projectId(), content.projectId()))
            .filter(n -> n.revisionOf() == null && !n.id().equals(self))
            .map(MemoryNote::id)
            .toList();
    if (!same.isEmpty()) {
      throw new MemoryException(
          MemoryException.Reason.NOTE_EXISTS,
          "a " + content.category() + " note with this title exists",
          same);
    }
  }

  /** Writes a new note where new notes go now: the vault if one is connected, else the database. */
  private void placeNew(MemoryNote note) {
    write(note, null, sources.vault().isPresent() ? vaultProvider : internal);
  }

  /** Writes a changed note where it already is. */
  private void placeAgain(MemoryNote note) {
    write(note, Placement.of(note), note.store() == NoteStore.INTERNAL ? internal : vaultProvider);
  }

  /** Has {@code provider} write the note, and records where it went and that DocGen wrote it. */
  private void write(MemoryNote note, Placement current, MemoryProvider provider) {
    Placement placed = provider.write(NoteDocument.of(note, folders.of(note.projectId())), current);
    note.placedIn(placed.store(), placed.sourceId(), placed.path(), placed.file());
    note.written();
  }

  /** Whether agents may write notes of this category without the user's approval. */
  private boolean automatic(MemoryCategory category) {
    return category != null && properties.automaticCategories().contains(category);
  }

  /** An ACTIVE note DocGen manages, unchanged since the version named by {@code baseHash}. */
  private MemoryNote writable(UUID id, String baseHash) {
    MemoryNote note = load(id);
    if (note.state() != NoteState.ACTIVE) {
      throw new MemoryException(
          MemoryException.Reason.INVALID_STATE, "a proposal is approved or rejected, not changed");
    }
    if (!note.isManaged()) {
      throw new MemoryException(
          MemoryException.Reason.NOTE_READ_ONLY,
          "this note was written outside DocGen; change it where it is");
    }
    if (!note.bodyHash().equals(baseHash)) {
      throw new MemoryException(
          MemoryException.Reason.NOTE_CONFLICT, "the note changed after the version you read");
    }
    return note;
  }

  /** The note's content with the update applied, checked like any text written through DocGen. */
  private NoteContent changed(MemoryNote note, NoteUpdate update) {
    NoteContent changed =
        checked(
            new NoteContent(
                note.category(),
                note.projectId(),
                update.title() == null ? note.title() : update.title(),
                update.body() == null ? note.body() : update.body()));
    if (!NoteText.titleKey(changed.title()).equals(note.titleKey())) {
      requireNoDuplicate(changed, note.id());
    }
    return changed;
  }

  private static void requireChange(NoteUpdate update) {
    Objects.requireNonNull(update, "update");
    if (update.title() == null && update.body() == null) {
      throw MemoryException.invalid("nothing to change: give a title, a body or both");
    }
    if (update.baseHash() == null || !SHA256.matcher(update.baseHash()).matches()) {
      throw MemoryException.invalid(
          "baseHash must be the contentHash of the version you read (64 hex digits)");
    }
  }

  private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

  /** A task an agent names must exist; its id is kept with the note and in the audit trail. */
  private void requireTask(UUID taskId) {
    if (taskId == null) {
      return;
    }
    try {
      tasks.get(taskId);
    } catch (TaskException e) {
      throw MemoryException.invalid("taskId names no task");
    }
  }

  private MemoryNote proposal(UUID id) {
    MemoryNote note = load(id);
    if (note.state() != NoteState.PROPOSED) {
      throw new MemoryException(
          MemoryException.Reason.INVALID_STATE, "this note is not a proposal");
    }
    return note;
  }

  private MemoryStatus statusNow() {
    MemoryStatus.Vault vault =
        sources
            .vault()
            .map(v ->
                new MemoryStatus.Vault(
                    v.location(),
                    v.folders().stream().map(VaultState.Folder::location).toList(),
                    v.connectedAt(),
                    v.syncedAt(),
                    reachable(v)))
            .orElse(null);
    MemoryStatus.Counts counts =
        new MemoryStatus.Counts(
            notes.countByState(NoteState.ACTIVE),
            notes.countByState(NoteState.PROPOSED),
            notes.countByStore(NoteStore.INTERNAL),
            notes.countByStore(NoteStore.VAULT),
            notes.countByStore(NoteStore.FOLDER));
    return new MemoryStatus(vault, counts);
  }

  private static boolean reachable(VaultState vault) {
    try {
      MarkdownVaultProvider.available(vault);
      return true;
    } catch (MemoryException e) {
      return false;
    }
  }

  /**
   * Scans the vault when the last scan is older than {@code docgen.memory.sync-after}, so that
   * edits made in Obsidian show up without an explicit sync. Skipped while a write holds the lock,
   * and never fatal: an unreachable vault leaves the catalog as it was, and the answer comes from
   * it.
   */
  private void refresh() {
    if (!lock.tryLock()) {
      return;
    }
    try {
      Optional<VaultState> vault = reads.execute(status -> sources.vault());
      if (vault.isEmpty()) {
        return;
      }
      Instant synced = vault.get().syncedAt();
      if (synced != null && synced.plus(properties.syncAfter()).isAfter(now())) {
        return;
      }
      scanner.scan(vault.get());
      placeWaiting(vault.get());
    } catch (MemoryException e) {
      log.warn("memory: the vault was not scanned ({}); answering from the catalog", e.reason());
    } catch (UncheckedIOException e) {
      log.warn("memory: the vault was not scanned; answering from the catalog");
    } finally {
      lock.unlock();
    }
  }

  /**
   * Writes the notes that were meant for the vault and are still in the database, because it could
   * not be reached or DocGen stopped at that moment. They are the ones made while it was connected:
   * older ones were never meant for it, and stay unless the user exports them (D-45, 9).
   *
   * <p>Comes after a scan, which finds the files that were written and not recorded.
   */
  private void placeWaiting(VaultState vault) {
    Map<UUID, NoteContent> waiting = new LinkedHashMap<>();
    reads.executeWithoutResult(status ->
        notes.findByStoreAndState(NoteStore.INTERNAL, NoteState.ACTIVE).stream()
            .filter(note -> note.createdAt().isAfter(vault.connectedAt()))
            .forEach(note -> waiting.put(note.id(), note.contentOf())));
    waiting.forEach(this::placeInVault);
  }

  /**
   * Writes a note the database has to the vault, with {@code content}. Not being able to is no
   * failure of whoever wrote the note: it is kept, and {@link #placeWaiting} tries again.
   */
  private void placeInVault(UUID id, NoteContent content) {
    try {
      transactions.executeWithoutResult(status -> {
        MemoryNote note = load(id);
        note.content(content);
        write(note, Placement.of(note), vaultProvider);
        note.touched(now());
        save(note);
        record(
            Actor.SYSTEM,
            "MEMORY_NOTE_UPDATED",
            note,
            note.taskId(),
            Map.of("store", NoteStore.VAULT.name()));
      });
    } catch (RuntimeException e) {
      log.warn("memory: note {} was not written to the vault: {}", id, e.getMessage());
    }
  }

  /** Moves the ACTIVE notes kept in the database to the vault, one transaction per note. */
  private int exportInternalNotes() {
    List<UUID> ids =
        reads.execute(status ->
            notes.findByStoreAndState(NoteStore.INTERNAL, NoteState.ACTIVE).stream()
                .map(MemoryNote::id)
                .toList());
    for (UUID id : ids) {
      transactions.executeWithoutResult(status -> {
        MemoryNote note = load(id);
        write(note, Placement.INTERNAL, vaultProvider);
        notes.saveAndFlush(note);
      });
    }
    return ids.size();
  }

  /** The vault's real path, checked by the same policy as a repository (no system folder...). */
  private Path vaultPath(String input) {
    try {
      return pathPolicy.validate(input);
    } catch (RepositoryPathException e) {
      throw MemoryException.invalidPath(
          MemoryException.Field.PATH, "the vault path is refused: " + e.problem(), e);
    }
  }

  /**
   * Checks the included folders (D-40): plain folders of the vault given relative to it, not
   * hidden, not {@code DocGen/} (read already), not inside one another, no link on the way. Returns
   * them '/'-separated and sorted.
   */
  static List<String> includedFolders(Path root, List<String> requested) {
    if (requested.size() > MAX_INCLUDED_FOLDERS) {
      throw invalidFolder("at most " + MAX_INCLUDED_FOLDERS + " folders");
    }
    Set<String> clean = new TreeSet<>();
    for (String raw : requested) {
      if (raw == null || raw.isBlank()) {
        throw invalidFolder("an included folder is empty");
      }
      String folder = NoteText.withoutTrailing(raw.strip().replace('\\', '/'), '/');
      if (folder.startsWith("/") || folder.matches("^[A-Za-z]:.*")) {
        throw invalidFolder("an included folder must be relative to the vault");
      }
      if (folder.length() > 500 || !AuthorizedWriter.isValidRelativePath(folder)) {
        throw invalidFolder("an included folder has an invalid name");
      }
      String[] segments = folder.split("/", -1);
      for (String segment : segments) {
        if (segment.isEmpty() || segment.startsWith(".")) {
          throw invalidFolder("an included folder has an empty, relative or hidden part");
        }
      }
      if (segments[0].equalsIgnoreCase(NoteFiles.NAMESPACE)) {
        throw invalidFolder(NoteFiles.NAMESPACE + "/ is always read; include folders outside it");
      }
      Path current = root;
      for (String segment : segments) {
        current = current.resolve(segment);
        if (Files.isSymbolicLink(current)) {
          throw invalidFolder("an included folder is a link: " + folder);
        }
      }
      if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
        throw invalidFolder("not a folder of the vault: " + folder);
      }
      try {
        if (!current.toRealPath().startsWith(root)) {
          throw invalidFolder("an included folder leads outside the vault: " + folder);
        }
      } catch (IOException e) {
        throw invalidFolder("not a folder of the vault: " + folder);
      }
      clean.add(folder);
    }
    for (String a : clean) {
      for (String b : clean) {
        if (!a.equals(b) && b.startsWith(a + "/")) {
          throw invalidFolder(b + " is inside " + a);
        }
      }
    }
    return List.copyOf(clean);
  }

  /**
   * Creates {@code DocGen/} and its four folders. Refuses a namespace that is a link or a file: a
   * link could send every later write outside the vault.
   */
  private static void prepareNamespace(Path root) {
    Path namespace = root.resolve(NoteFiles.NAMESPACE);
    List<Path> folders = new ArrayList<>();
    folders.add(namespace);
    MemoryCategory.TOP_FOLDERS.forEach(f -> folders.add(namespace.resolve(f)));
    try {
      for (Path folder : folders) {
        if (Files.isSymbolicLink(folder)) {
          throw namespaceRefused(
              "a DocGen folder of the vault is a link: " + root.relativize(folder));
        }
        if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
          Files.createDirectory(folder);
        } else if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
          throw namespaceRefused("not a folder: " + root.relativize(folder));
        }
      }
      if (!namespace.toRealPath().startsWith(root)) {
        throw namespaceRefused("the DocGen folder leads outside the vault");
      }
    } catch (IOException e) {
      throw MarkdownVaultProvider.unavailable(e);
    }
  }

  private static MemoryException invalidFolder(String detail) {
    return MemoryException.invalidPath(MemoryException.Field.INCLUDED_FOLDERS, detail, null);
  }

  /** The vault's own {@code DocGen/} folder is unusable: the vault path is at fault. */
  private static MemoryException namespaceRefused(String detail) {
    return MemoryException.invalidPath(MemoryException.Field.PATH, detail, null);
  }

  private static MemoryException notConnected() {
    return new MemoryException(MemoryException.Reason.VAULT_NOT_CONNECTED, "no vault is connected");
  }

  private MemoryNote load(UUID id) {
    return notes.findById(id).orElseThrow(() -> MemoryException.notFound(id));
  }

  /** The audit trail and the event say what happened to which note, never the note's text. */
  private void record(
      Actor actor, String action, MemoryNote note, UUID taskId, Map<String, Object> more) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("noteId", note.id().toString());
    detail.put("category", String.valueOf(note.category()));
    detail.put("store", note.store().name());
    detail.putAll(more);
    audit.record(actor, action, note.projectId(), taskId, detail);
    Map<String, Object> changed = new LinkedHashMap<>();
    changed.put("noteId", note.id().toString());
    changed.put("projectId", note.projectId() == null ? null : note.projectId().toString());
    // MEMORY_NOTE_CREATED, MEMORY_PROPOSAL_APPROVED: the last word is the change.
    changed.put("change", action.substring(action.lastIndexOf('_') + 1));
    events.append(EventType.MEMORY_NOTE_CHANGED, taskId, changed);
  }

  private Instant now() {
    return clock.instant();
  }

  private <T> T locked(Supplier<T> work) {
    lock.lock();
    try {
      return transactions.execute(status -> work.get());
    } catch (MemoryException e) {
      if (e.reason() == MemoryException.Reason.NOTE_CONFLICT) {
        rescanAfterConflict();
      }
      throw e;
    } finally {
      lock.unlock();
    }
  }

  /**
   * A conflict usually means the user changed a file in the vault since the last scan. Reading the
   * vault now, after the failed write rolled back, lets the caller's next read show the user's text
   * and its new hash, so that the caller can redo the change on it.
   */
  private void rescanAfterConflict() {
    sources
        .vault()
        .ifPresent(vault -> {
          try {
            scanner.scan(vault);
          } catch (MemoryException | UncheckedIOException e) {
            log.warn("memory: the vault was not scanned after a conflict ({})", e.getMessage());
          }
        });
  }
}
