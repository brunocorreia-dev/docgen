package io.github.brunocorreiadev.docgen.backend.documents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface DocumentRepository extends JpaRepository<Document, UUID> {

  List<Document> findByProjectIdOrderByTargetPathAsc(UUID projectId);

  Optional<Document> findByProjectIdAndTargetPath(UUID projectId, String targetPath);
}
