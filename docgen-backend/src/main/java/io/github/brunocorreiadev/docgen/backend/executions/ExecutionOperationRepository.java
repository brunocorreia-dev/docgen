package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ExecutionOperationRepository extends JpaRepository<ExecutionOperation, UUID> {

  List<ExecutionOperation> findByTaskIdOrderByNumberAsc(UUID taskId);

  List<ExecutionOperation> findByExecutionIdOrderByNumberAsc(UUID executionId);

  Optional<ExecutionOperation> findByTaskIdAndNumber(UUID taskId, int number);

  Optional<ExecutionOperation> findTopByTaskIdOrderByNumberDesc(UUID taskId);
}
