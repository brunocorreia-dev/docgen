package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface TaskCheckpointRepository extends JpaRepository<TaskCheckpoint, UUID> {

  List<TaskCheckpoint> findByTaskIdOrderBySequenceAsc(UUID taskId);

  Optional<TaskCheckpoint> findTopByTaskIdOrderBySequenceDesc(UUID taskId);
}
