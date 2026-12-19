package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface TaskTransitionRepository extends JpaRepository<TaskTransition, UUID> {

  List<TaskTransition> findByTaskIdOrderBySequenceAsc(UUID taskId);

  Optional<TaskTransition> findTopByTaskIdOrderBySequenceDesc(UUID taskId);
}
