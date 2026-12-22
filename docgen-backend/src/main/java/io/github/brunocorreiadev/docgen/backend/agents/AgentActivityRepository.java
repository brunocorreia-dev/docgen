package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

interface AgentActivityRepository extends JpaRepository<AgentActivity, UUID> {

  Optional<AgentActivity> findTopByTaskIdOrderBySequenceDesc(UUID taskId);

  List<AgentActivity> findByTaskIdAndSequenceGreaterThanOrderBySequenceAsc(
      UUID taskId, int sequence, Limit limit);
}
