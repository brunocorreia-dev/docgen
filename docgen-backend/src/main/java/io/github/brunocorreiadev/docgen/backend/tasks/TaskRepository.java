package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface TaskRepository extends JpaRepository<Task, UUID> {

  List<Task> findByStateIn(Collection<TaskState> states);

  long countByStateNotIn(Collection<TaskState> states);

  boolean existsByProjectIdAndStateNotIn(UUID projectId, Collection<TaskState> states);
}
