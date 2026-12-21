package io.github.brunocorreiadev.docgen.backend.memory;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The keyset query behind {@link MemoryService#list}, newest change first. One query per page and
 * no count, as for tasks: the page asks for one row more than its size.
 */
@Component
class NoteSearch {

  @PersistenceContext private EntityManager entityManager;

  /** Up to {@code query.limit() + 1} notes after {@code after} (null: from the start). */
  List<MemoryNote> page(NoteQuery query, NoteCursor.Position after) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<MemoryNote> select = cb.createQuery(MemoryNote.class);
    Root<MemoryNote> note = select.from(MemoryNote.class);
    Path<Instant> key = note.get("updatedAt");
    Path<UUID> id = note.get("id");

    List<Predicate> where = new ArrayList<>();
    if (query.projectId() != null) {
      where.add(cb.equal(note.get("projectId"), query.projectId()));
    }
    if (query.category() != null) {
      where.add(cb.equal(note.get("category"), query.category()));
    }
    if (query.state() != null) {
      where.add(cb.equal(note.get("state"), query.state()));
    }
    if (query.idPrefix() != null) {
      // NoteQuery allows only hex digits and dashes, so the text holds no LIKE wildcard.
      where.add(cb.like(id.cast(String.class), query.idPrefix() + "%"));
    }
    if (after != null) {
      where.add(
          cb.or(
              cb.lessThan(key, after.at()),
              cb.and(cb.equal(key, after.at()), cb.lessThan(id, after.id()))));
    }
    select.select(note).where(where.toArray(Predicate[]::new)).orderBy(cb.desc(key), cb.desc(id));
    return entityManager.createQuery(select).setMaxResults(query.limit() + 1).getResultList();
  }
}
