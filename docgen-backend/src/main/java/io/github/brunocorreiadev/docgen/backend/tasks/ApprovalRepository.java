package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ApprovalRepository extends JpaRepository<Approval, UUID> {

  Optional<Approval> findByTaskIdAndState(UUID taskId, ApprovalState state);

  List<Approval> findByTaskIdInAndState(Collection<UUID> taskIds, ApprovalState state);

  Optional<Approval> findByTaskIdAndKindAndSubjectVersionAndState(
      UUID taskId, ApprovalKind kind, int subjectVersion, ApprovalState state);

  boolean existsByTaskIdAndKindAndSubjectVersionGreaterThanEqual(
      UUID taskId, ApprovalKind kind, int subjectVersion);
}
