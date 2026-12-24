package io.github.brunocorreiadev.docgen.backend.operations;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface OperationRepository extends JpaRepository<Operation, UUID> {

  List<Operation> findByProjectIdOrderByCreatedAtDesc(UUID projectId);

  List<Operation> findTop200ByOrderByCreatedAtDesc();

  List<Operation> findByStateIn(Collection<OperationState> states);

  List<Operation> findTop20ByProjectIdAndTypeOrderByCreatedAtDesc(UUID projectId, String type);
}
