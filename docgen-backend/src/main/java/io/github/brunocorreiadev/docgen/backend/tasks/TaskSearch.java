package io.github.brunocorreiadev.docgen.backend.tasks;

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
 * The keyset query behind {@link TaskService#list}. One query per page, no count: the page asks for
 * one row more than its size to know whether another page follows.
 */
@Component
class TaskSearch {

  @PersistenceContext private EntityManager entityManager;

  /** Up to {@code query.limit() + 1} tasks after {@code after} (null: from the start). */
  List<Task> page(TaskQuery query, TaskCursor.Position after) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<Task> select = cb.createQuery(Task.class);
    Root<Task> task = select.from(Task.class);
    Path<Instant> key =
        task.get(query.sort() == TaskQuery.Sort.CREATED_AT ? "createdAt" : "updatedAt");
    Path<UUID> id = task.get("id");

    List<Predicate> where = new ArrayList<>();
    if (query.projectId() != null) {
      where.add(cb.equal(task.get("projectId"), query.projectId()));
    }
    if (!query.states().isEmpty()) {
      where.add(task.get("state").in(query.states()));
    }
    if (query.idPrefix() != null) {
      // The prefix holds only hex digits and dashes (TaskQuery checks it), so it adds no LIKE
      // wildcard of its own; H2 writes a UUID as lowercase canonical text.
      where.add(cb.like(id.cast(String.class), query.idPrefix() + "%"));
    }
    if (after != null) {
      // (key, id) strictly after the cursor in the page's order; the id breaks ties between
      // tasks with the same instant, so no task is skipped or listed twice.
      where.add(
          query.descending()
              ? cb.or(
                  cb.lessThan(key, after.at()),
                  cb.and(cb.equal(key, after.at()), cb.lessThan(id, after.id())))
              : cb.or(
                  cb.greaterThan(key, after.at()),
                  cb.and(cb.equal(key, after.at()), cb.greaterThan(id, after.id()))));
    }
    select
        .select(task)
        .where(where.toArray(Predicate[]::new))
        .orderBy(
            query.descending()
                ? List.of(cb.desc(key), cb.desc(id))
                : List.of(cb.asc(key), cb.asc(id)));
    return entityManager.createQuery(select).setMaxResults(query.limit() + 1).getResultList();
  }
}
