package io.github.brunocorreiadev.docgen.backend.commands;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ProjectCommandRepository extends JpaRepository<ProjectCommand, UUID> {

  List<ProjectCommand> findByProjectIdOrderByNameAsc(UUID projectId);

  Optional<ProjectCommand> findByProjectIdAndName(UUID projectId, String name);

  long countByProjectId(UUID projectId);
}
