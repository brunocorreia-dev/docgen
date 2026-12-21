package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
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
 * back in the catalog.
 */
@Service
public class MemoryService {

  private final MemoryNoteRepository notes;
  private final NoteSearch search;
  private final LexicalIndex index;
  private final InternalMemoryProvider internal;
  private final ProjectFolders folders;
  private final ProjectService projects;
  private final AuditService audit;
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
      InternalMemoryProvider internal,
      ProjectFolders folders,
      ProjectService projects,
      AuditService audit,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.notes = notes;
    this.search = search;
    this.index = index;
    this.internal = internal;
    this.folders = folders;
    this.projects = projects;
    this.audit = audit;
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
      place(note, null);
      save(note);
      record(Actor.USER, "MEMORY_NOTE_CREATED", note);
      return NoteDetail.of(note);
    });
  }

  public NoteDetail get(UUID id) {
    Objects.requireNonNull(id, "id");
    return reads.execute(status -> NoteDetail.of(load(id)));
  }

  public NotePage list(NoteQuery query) {
    Objects.requireNonNull(query, "query");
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

  // ---------------------------------------------------------------------------------------------

  /**
   * Saves a note and its terms. The row is flushed first: the terms refer to it, and the index
   * writes them with plain SQL in the same transaction.
   */
  private void save(MemoryNote note) {
    IndexedText text = IndexedText.of(note.title(), note.body());
    note.termCount(text.length());
    notes.saveAndFlush(note);
    index.write(note.id(), text);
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

  /** Writes the note where new content goes now, and records where it went. */
  private void place(MemoryNote note, Placement current) {
    MemoryProvider target = internal;
    Placement placed = target.write(NoteDocument.of(note, folders.of(note.projectId())), current);
    note.placedIn(placed.store(), placed.sourceId(), placed.path(), placed.file());
    note.written();
  }

  private MemoryNote load(UUID id) {
    return notes.findById(id).orElseThrow(() -> MemoryException.notFound(id));
  }

  /** The audit trail keeps what happened to which note, never the note's text. */
  private void record(Actor actor, String action, MemoryNote note) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("noteId", note.id().toString());
    detail.put("category", String.valueOf(note.category()));
    detail.put("store", note.store().name());
    audit.record(actor, action, note.projectId(), note.taskId(), detail);
  }

  private Instant now() {
    return clock.instant();
  }

  private <T> T locked(Supplier<T> work) {
    lock.lock();
    try {
      return transactions.execute(status -> work.get());
    } finally {
      lock.unlock();
    }
  }
}
