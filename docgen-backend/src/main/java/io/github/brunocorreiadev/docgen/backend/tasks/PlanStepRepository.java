package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PlanStepRepository extends JpaRepository<PlanStep, UUID> {

  List<PlanStep> findByPlanIdOrderByIndexAsc(UUID planId);
}
