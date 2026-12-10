package io.github.brunocorreiadev.docgen.backend.workspace;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ProjectRepository extends JpaRepository<Project, UUID> {

  boolean existsByRepositoryPath(String repositoryPath);

  List<Project> findAllByOrderByNameAscCreatedAtAsc();
}
