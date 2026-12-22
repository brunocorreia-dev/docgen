package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

interface ExecutionLogRepository extends JpaRepository<ExecutionLogLine, UUID> {

  Optional<ExecutionLogLine> findTopByExecutionIdOrderBySequenceDesc(UUID executionId);

  List<ExecutionLogLine> findByExecutionIdAndSequenceGreaterThanOrderBySequenceAsc(
      UUID executionId, int sequence, Limit limit);
}
