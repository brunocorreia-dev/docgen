package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.PackagedFile;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException.Reason;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetResult.Snippet;
import io.github.brunocorreiadev.docgen.backend.search.CodeTerms;
import io.github.brunocorreiadev.docgen.backend.workspace.OpenedProject;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;

/**
 * Finds the parts of a project that matter for a request, without sending the whole repository to a
 * model (B6-T4, D-46).
 *
 * <p>Everything a snippet says went through the file guardian: ignored and sensitive files are not
 * searched, and secrets are replaced before a file is cut or its words are kept. So a search can
 * neither return a secret nor confirm a guess about one.
 */
@Service
public class SnippetService {

  /** Most words of a query looked up; a request can be a whole paragraph. */
  static final int MAX_QUERY_TERMS = 32;

  /** Most snippets of one file, so that a large class does not use up the budget alone. */
  static final int MAX_PER_FILE = 3;

  /** Projects whose index stays in memory; the one not used for the longest goes first. */
  private static final int MAX_INDEXES = 2;

  /** Hits looked at for ones that still fit once the budget is nearly spent. */
  private static final int MAX_EXAMINED = 200;

  private final ProjectService projects;
  private final FileGuardian guardian;

  /** Guards the indexes: they are updated and searched by one request at a time. */
  private final ReentrantLock lock = new ReentrantLock();

  private final Map<UUID, SnippetIndex> indexes =
      new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, SnippetIndex> eldest) {
          return size() > MAX_INDEXES;
        }
      };

  SnippetService(ProjectService projects, FileGuardian guardian) {
    this.projects = projects;
    this.guardian = guardian;
  }

  /**
   * The best snippets that fit the budget, best first. The index is brought up to date first, so
   * the answer is about the files as they are now.
   *
   * @throws KnowledgeException with {@code INVALID_QUERY} for a text without words, or {@code
   *     REPOSITORY_UNAVAILABLE}
   */
  public SnippetResult search(SnippetQuery query) {
    ThreadGuard.requireNotUiThread("snippet search");
    OpenedProject opened = projects.open(query.projectId());
    List<String> terms =
        CodeTerms.of(query.text()).stream().distinct().limit(MAX_QUERY_TERMS).toList();
    if (terms.isEmpty()) {
      throw new KnowledgeException(Reason.INVALID_QUERY, "the text has no word to look for");
    }
    if (opened.repositoryStatus() != RepositoryStatus.AVAILABLE) {
      throw new KnowledgeException(
          Reason.REPOSITORY_UNAVAILABLE,
          opened.repositoryStatus() == RepositoryStatus.MISSING
              ? "it is no longer at its path"
              : "it cannot be read");
    }
    Inventory inventory = guardian.inventory(opened.project());
    FileGuardian.Reader reader = guardian.reader(opened.project(), inventory);
    ModuleMapper.Contents contents =
        path -> reader.read(path).map(PackagedFile::content).orElse(null);

    List<SnippetIndex.Hit> hits;
    boolean partial;
    lock.lock();
    try {
      SnippetIndex index =
          indexes.computeIfAbsent(
              query.projectId(), id -> new SnippetIndex(SnippetIndex.Limits.DEFAULT));
      index.update(inventory.files(), contents);
      hits = index.search(terms);
      partial = index.truncated() || inventory.truncated();
    } finally {
      lock.unlock();
    }
    return select(query, terms, hits, contents, partial);
  }

  /** Fills the budget with the best hits, reading their text again. */
  private static SnippetResult select(
      SnippetQuery query,
      List<String> terms,
      List<SnippetIndex.Hit> hits,
      ModuleMapper.Contents contents,
      boolean partial) {
    Map<String, List<Chunker.Chunk>> read = new HashMap<>();
    Map<String, Integer> perFile = new HashMap<>();
    List<Snippet> chosen = new ArrayList<>();
    int tokens = 0;
    for (SnippetIndex.Hit hit : hits.subList(0, Math.min(hits.size(), MAX_EXAMINED))) {
      if (chosen.size() == query.limit()) {
        break;
      }
      if (perFile.getOrDefault(hit.path(), 0) == MAX_PER_FILE) {
        continue;
      }
      List<Chunker.Chunk> chunks =
          read.computeIfAbsent(
              hit.path(),
              path -> {
                String content = contents.read(path);
                // Changed since it was indexed a moment ago: its line numbers mean nothing now.
                return content == null || content.hashCode() != hit.textHash()
                    ? List.of()
                    : Chunker.chunk(path, content);
              });
      for (Chunker.Chunk chunk : chunks) {
        if (chunk.startLine() != hit.startLine()) {
          continue;
        }
        int cost = Tokens.ofPiece(hit.path(), chunk.text());
        // One that does not fit is passed over: a shorter one further down still may.
        if (tokens + cost <= query.maxTokens()) {
          tokens += cost;
          perFile.merge(hit.path(), 1, Integer::sum);
          chosen.add(
              new Snippet(
                  hit.path(),
                  chunk.startLine(),
                  chunk.endLine(),
                  Languages.of(hit.path()),
                  chunk.label(),
                  chunk.text(),
                  cost,
                  hit.score()));
        }
        break;
      }
    }
    return new SnippetResult(terms, chosen, tokens, partial);
  }
}
