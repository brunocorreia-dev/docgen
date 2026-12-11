package io.github.brunocorreiadev.docgen.backend.documents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface DocumentVersionRepository extends JpaRepository<DocumentVersion, UUID> {

  List<DocumentVersion> findByDocumentIdOrderByNumberDesc(UUID documentId);

  Optional<DocumentVersion> findFirstByDocumentIdOrderByNumberDesc(UUID documentId);
}
