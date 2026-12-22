package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ExecutionStepRepository extends JpaRepository<ExecutionStep, UUID> {

  List<ExecutionStep> findByExecutionIdOrderByIndexAsc(UUID executionId);

  Optional<ExecutionStep> findByExecutionIdAndIndex(UUID executionId, int index);
}
