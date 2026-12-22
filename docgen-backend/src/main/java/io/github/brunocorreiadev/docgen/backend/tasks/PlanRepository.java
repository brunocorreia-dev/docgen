package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PlanRepository extends JpaRepository<Plan, UUID> {

  Optional<Plan> findTopByTaskIdOrderByVersionDesc(UUID taskId);

  Optional<Plan> findByTaskIdAndVersion(UUID taskId, int version);
}
