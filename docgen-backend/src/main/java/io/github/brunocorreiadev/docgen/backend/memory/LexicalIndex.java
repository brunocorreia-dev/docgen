package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.search.Bm25;
import io.github.brunocorreiadev.docgen.backend.search.Terms;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The inverted index of the memory and its BM25 ranking, in plain tables of the database (D-41): no
 * search engine to ship, start or keep in step with H2. It is enough for the size of a personal
 * memory (thousands of notes); ADR 0016 names the measurement that would justify something else.
 *
 * <p>Every note is indexed, proposals included, so approving one needs no new work; only ACTIVE
 * notes are searched and only they count in the statistics. The caller runs each method inside its
 * transaction, so a note and its terms change together.
 */
@Component
class LexicalIndex {

  /** Distinct terms of a query that are looked up; more would only slow the query down. */
  static final int MAX_QUERY_TERMS = 32;

  private final JdbcTemplate jdbc;

  LexicalIndex(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** A note found by a search and its score. */
  record Scored(UUID noteId, double score) {}

  /** Replaces the terms of a note. The note's row must already be in the database. */
  void write(UUID noteId, IndexedText text) {
    jdbc.update("DELETE FROM memory_index_term WHERE note_id = ?", noteId);
    List<Object[]> rows = new ArrayList<>(text.frequencies().size());
    text.frequencies()
        .forEach((term, frequency) -> rows.add(new Object[] {term, noteId, frequency}));
    if (!rows.isEmpty()) {
      jdbc.batchUpdate(
          "INSERT INTO memory_index_term (term, note_id, frequency) VALUES (?, ?, ?)", rows);
    }
  }

  /** A note that shares terms with a text: how many, and how many distinct ones it has itself. */
  record Shared(UUID noteId, int shared, int own) {}

  /**
   * The notes a new one about the project could repeat, with the terms they share with it.
   * Proposals count, since approving one would make it knowledge; session reports do not, because
   * they tell what happened to whoever wrote the text being compared.
   *
   * @param terms distinct, already folded terms
   */
  List<Shared> sharing(Collection<String> terms, UUID projectId) {
    if (terms.isEmpty()) {
      return List.of();
    }
    List<Object> args = new ArrayList<>(terms);
    args.add(projectId);
    return jdbc.query(
        "SELECT n.id, COUNT(*), (SELECT COUNT(*) FROM memory_index_term o WHERE o.note_id = n.id)"
            + " FROM memory_index_term t JOIN memory_note n ON n.id = t.note_id WHERE t.term IN ("
            + String.join(", ", Collections.nCopies(terms.size(), "?"))
            + ") AND (n.project_id = ? OR n.project_id IS NULL) AND n.revision_of IS NULL"
            + " AND (n.category IS NULL OR n.category <> 'SESSION') GROUP BY n.id",
        (rs, row) -> new Shared(rs.getObject(1, UUID.class), rs.getInt(2), rs.getInt(3)),
        args.toArray());
  }

  /**
   * The ACTIVE notes that contain at least one of the terms, best first; notes with the same score
   * are ordered by their last change, newest first.
   *
   * @param terms distinct, already folded terms ({@link Terms#of})
   * @param projectId null: every note; otherwise the project's notes and the global ones
   * @param category null for every category
   */
  List<Scored> search(List<String> terms, UUID projectId, MemoryCategory category, int limit) {
    if (terms.isEmpty()) {
      return List.of();
    }
    String in = String.join(", ", Collections.nCopies(terms.size(), "?"));

    // Collection statistics over every searchable note, not only the filtered ones: a filter
    // narrows the answer, it does not change how rare a word is in the memory.
    Map<String, Object> stats =
        jdbc.queryForMap(
            "SELECT COUNT(*) AS notes, COALESCE(AVG(CAST(term_count AS DOUBLE)), 0) AS average"
                + " FROM memory_note WHERE state = 'ACTIVE'");
    long notes = ((Number) stats.get("notes")).longValue();
    double average = ((Number) stats.get("average")).doubleValue();
    Map<String, Double> idf = new HashMap<>();
    jdbc.query(
        "SELECT t.term, COUNT(*) FROM memory_index_term t JOIN memory_note n ON n.id = t.note_id"
            + " WHERE n.state = 'ACTIVE' AND t.term IN ("
            + in
            + ") GROUP BY t.term",
        rs -> {
          idf.put(rs.getString(1), Bm25.idf(notes, rs.getLong(2)));
        },
        terms.toArray());

    StringBuilder sql =
        new StringBuilder(
                "SELECT t.note_id, t.term, t.frequency, n.term_count, n.updated_at"
                    + " FROM memory_index_term t JOIN memory_note n ON n.id = t.note_id"
                    + " WHERE n.state = 'ACTIVE' AND t.term IN (")
            .append(in)
            .append(')');
    List<Object> args = new ArrayList<>(terms);
    if (projectId != null) {
      sql.append(" AND (n.project_id = ? OR n.project_id IS NULL)");
      args.add(projectId);
    }
    if (category != null) {
      sql.append(" AND n.category = ?");
      args.add(category.name());
    }
    Map<UUID, Double> scores = new HashMap<>();
    Map<UUID, Instant> changed = new HashMap<>();
    jdbc.query(
        sql.toString(),
        rs -> {
          UUID id = rs.getObject(1, UUID.class);
          double score =
              Bm25.term(
                  idf.getOrDefault(rs.getString(2), 0.0), rs.getInt(3), rs.getInt(4), average);
          scores.merge(id, score, Double::sum);
          changed.putIfAbsent(id, rs.getObject(5, Timestamp.class).toInstant());
        },
        args.toArray());

    return scores.entrySet().stream()
        .map(e -> new Scored(e.getKey(), e.getValue()))
        .sorted(
            Comparator.comparingDouble(Scored::score)
                .reversed()
                .thenComparing(s -> changed.get(s.noteId()), Comparator.reverseOrder())
                .thenComparing(Scored::noteId))
        .limit(limit)
        .toList();
  }
}
