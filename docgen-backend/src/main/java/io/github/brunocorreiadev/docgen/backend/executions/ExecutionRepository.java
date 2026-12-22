package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ExecutionRepository extends JpaRepository<Execution, UUID> {

  Optional<Execution> findTopByTaskIdOrderByNumberDesc(UUID taskId);

  List<Execution> findByTaskIdOrderByNumberAsc(UUID taskId);
}
