package io.github.brunocorreiadev.docgen.backend.requirements;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RequirementRepository extends JpaRepository<Requirement, UUID> {

  List<Requirement> findByProjectIdOrderByNumberAsc(UUID projectId);
}
