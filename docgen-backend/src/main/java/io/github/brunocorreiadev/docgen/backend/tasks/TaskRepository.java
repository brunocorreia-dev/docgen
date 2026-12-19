package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TaskRepository extends JpaRepository<Task, UUID> {

  List<Task> findByStateIn(Collection<TaskState> states);

  long countByStateNotIn(Collection<TaskState> states);

  boolean existsByProjectIdAndStateNotIn(UUID projectId, Collection<TaskState> states);

  /**
   * Tasks whose id, in its canonical text form, starts with the pattern's prefix. The caller passes
   * {@code "<prefix>%"} with a prefix already checked to hold no other LIKE wildcard.
   */
  @Query("select t from Task t where cast(t.id as String) like :pattern order by t.id")
  List<Task> findByIdLike(@Param("pattern") String pattern, Pageable page);
}
