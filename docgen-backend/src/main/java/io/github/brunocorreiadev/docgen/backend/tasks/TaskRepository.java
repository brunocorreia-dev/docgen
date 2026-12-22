package io.github.brunocorreiadev.docgen.backend.tasks;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TaskRepository extends JpaRepository<Task, UUID> {

  /**
   * The task, locked until the transaction ends. Every change to a task starts here: since the
   * agents work in the background, a change by the user (cancel, reject) can meet one by an agent,
   * and the second one must wait and then see the new state, not fail on the version column.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from Task t where t.id = :id")
  Optional<Task> findForUpdate(@Param("id") UUID id);

  List<Task> findByStateIn(Collection<TaskState> states);

  long countByStateNotIn(Collection<TaskState> states);

  boolean existsByProjectIdAndStateNotIn(UUID projectId, Collection<TaskState> states);
}
