package io.github.brunocorreiadev.docgen.backend.audit;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface AuditEventRepository extends JpaRepository<AuditEvent, UUID> {

  List<AuditEvent> findByTaskIdOrderByOccurredAtAscIdAsc(UUID taskId);

  List<AuditEvent> findByProjectIdOrderByOccurredAtAscIdAsc(UUID projectId);
}
